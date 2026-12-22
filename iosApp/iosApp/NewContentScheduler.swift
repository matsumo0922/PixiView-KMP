import BackgroundTasks
import OSLog
import UIKit
import UserNotifications
import shared

/// 起動時の登録、権限の再照会と予約の更新をメインスレッドで管理する。
@MainActor final class NewContentScheduler: @preconcurrency RefreshBridge {
    static let shared = NewContentScheduler()
    private let runtime = NotificationRuntime.shared
    private let center = UNUserNotificationCenter.current()
    private let scheduler = BGTaskScheduler.shared
    private let log = Logger(subsystem: Bundle.main.bundleIdentifier ?? "PixiView", category: "NewContent")
    private let identifier = (Bundle.main.bundleIdentifier ?? "") + ".new-content.refresh"
    private let intervalKey = "new-content.interval"
    private var registered = false
    private var preferences: Preferences?
    private var authorization: UNNotificationSettings?
    private var waitingForSettings = false
    private var permissionGeneration = 0
    private var scheduling: Task<Void, Never>?
    private var active: Run?
    private var loggedOut = false

    private struct Preferences: Equatable {
        let posts: Bool
        let messages: Bool
    }

    @MainActor private final class Run {
        let start = Date()
        let completion: RefreshCompletion
        var publisher: SystemNoticePublisher?

        @MainActor init(task: BGTask) {
            completion = RefreshCompletion { success in task.setTaskCompleted(success: success) }
        }
    }

    private var policy: RefreshPolicy {
        let saved = UserDefaults.standard.integer(forKey: intervalKey)
        let hours = (1...168).contains(saved) ? saved : 3
        guard let preferences, let authorization else {
            return RefreshPolicy(hours: hours, enabled: nil)
        }
        let enabled = (preferences.posts || preferences.messages) && authorization.permitsNewContent
        return RefreshPolicy(hours: hours, enabled: enabled)
    }

    func register() {
        runtime.install(platform: self)
        registered = scheduler.register(forTaskWithIdentifier: identifier, using: .main) { [weak self] task in
            guard let self, task is BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            self.launch(task)
        }
        log.info("refresh register=\(self.registered, privacy: .public)")
    }

    func activated() {
        let returned = waitingForSettings
        waitingForSettings = false
        readPermission(completed: returned)
    }

    func requestPermission() {
        guard let authorization else { return readPermission(completed: true) }
        switch authorization.authorizationStatus {
        case .notDetermined:
            Task {
                do {
                    runtime.requested(settings: false)
                    _ = try await center.requestAuthorization(options: [.alert, .sound])
                } catch {
                    log.error("permission failed code=\((error as NSError).code, privacy: .public)")
                }
                readPermission(completed: true)
            }
        case .denied:
            let path: String
            if #available(iOS 16.0, *) { path = UIApplication.openNotificationSettingsURLString }
            else { path = UIApplication.openSettingsURLString }
            guard let url = URL(string: path) else { return readPermission(completed: true) }
            waitingForSettings = true
            runtime.requested(settings: true)
            UIApplication.shared.open(url) { [weak self] success in
                if !success { self?.activated() }
            }
        default:
            readPermission(completed: true)
        }
    }

    private var needsPermissionResult = false

    private func readPermission(completed: Bool) {
        needsPermissionResult = needsPermissionResult || completed
        permissionGeneration += 1
        let generation = permissionGeneration
        Task {
            let settings = await center.notificationSettings()
            guard generation == permissionGeneration else { return }
            authorization = settings
            runtime.permission(granted: settings.permitsNewContent, denied: settings.authorizationStatus == .denied,
                               completed: needsPermissionResult)
            needsPermissionResult = false
            reconcile()
        }
    }

    func updatePreferences(posts: Bool, messages: Bool) {
        loggedOut = false
        let next = Preferences(posts: posts, messages: messages)
        if preferences != next && (!posts || !messages) { interrupt() }
        preferences = next
        reconcile()
    }

    func logout() {
        loggedOut = true
        preferences = nil
        interrupt()
        enqueue { self.cancelReservation() }
        runtime.clear(posts: true, messages: true)
        Task {
            let delivered = await center.deliveredNotifications()
            let keys = delivered.map { $0.request.identifier }.filter { $0.hasPrefix("new.") }
            center.removeDeliveredNotifications(withIdentifiers: keys)
        }
    }

    private func reconcile() {
        guard let preferences, let authorization else { return }
        let blocked = !authorization.permitsNewContent
        if blocked { interrupt() }
        if blocked || !preferences.posts || !preferences.messages {
            runtime.clear(posts: blocked || !preferences.posts, messages: blocked || !preferences.messages)
        }
        enqueue {
            let requests = await self.scheduler.pendingTaskRequests()
            let pending = requests.contains { $0.identifier == self.identifier }
            let action = self.policy.reconcile(now: Date(), pending: pending)
            await self.apply(action)
        }
    }

    // 予約の照会・変更・取消を直列化し、遅れて完了した submit に取消を追い越させない。
    private func enqueue(_ operation: @escaping @MainActor () async -> Void) {
        let previous = scheduling
        scheduling = Task {
            await previous?.value
            await operation()
        }
    }

    private func apply(_ action: RefreshPolicy.Action) async {
        switch action {
        case .keep: return
        case .cancel: cancelReservation()
        case .schedule(let date):
            guard registered, !loggedOut, policy.enabled != false else { return }
            let request = BGAppRefreshTaskRequest(identifier: identifier)
            request.earliestBeginDate = date
            do {
                if #available(iOS 27.0, *) { try await scheduler.submitTaskRequest(request) }
                else { try scheduler.submit(request) }
                log.info("refresh submit hours=\(self.policy.hours, privacy: .public)")
            } catch {
                log.error("refresh submit failed code=\((error as NSError).code, privacy: .public)")
            }
        }
    }

    private func cancelReservation() {
        scheduler.cancel(taskRequestWithIdentifier: identifier)
        log.info("refresh cancel")
    }

    private func launch(_ task: BGTask) {
        interrupt()
        let run = Run(task: task)
        active = run
        task.expirationHandler = { [weak self, weak run] in
            Task { @MainActor in
                guard let self, let run, self.active === run else { return }
                self.log.info("refresh expired")
                self.interrupt()
            }
        }
        log.info("refresh launch")
        enqueue {
            // 今回の通信や権限照会が失敗しても次の実行機会を残す。
            await self.apply(self.policy.next(after: run.start))
            guard self.active === run else { return }
            let settings = await self.center.notificationSettings()
            guard self.active === run else { return }
            let publisher = SystemNoticePublisher(settings: settings)
            run.publisher = publisher
            // 資格情報の判定は Kotlin がログを構成した後に行う。保存設定が未確認のときは予約を維持する。
            if !publisher.authorized && self.preferences != nil { self.cancelReservation() }
            self.startCheck(run, publisher: publisher)
        }
    }

    private func startCheck(_ run: Run, publisher: SystemNoticePublisher) {
        // 完了を予約の直列処理内で待つと、確認中に更新された間隔を反映できない。
        runtime.start(publisher: publisher) { [weak self] result in
            let success = result.boolValue
            Task { @MainActor in
                guard let self, self.active === run else { return }
                self.enqueue { self.finish(run, success: success) }
            }
        }
    }

    func updateInterval(hours: Int32) {
        guard let run = active, Int(hours) != policy.hours else { return }
        UserDefaults.standard.set(Int(hours), forKey: intervalKey)
        let action = policy.next(after: run.start)
        enqueue { await self.apply(action) }
    }

    private func interrupt() {
        guard let run = active else { return }
        run.publisher?.cancel()
        runtime.cancel()
        finish(run, success: false)
    }

    private func finish(_ run: Run, success: Bool) {
        guard active === run else { return }
        active = nil
        log.info("refresh finish success=\(success, privacy: .public)")
        run.completion.finish(success)
    }
}
