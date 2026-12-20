import BackgroundTasks
import OSLog
import UIKit
import shared

/// 実際の転送は Kotlin の待機列が所有する。システムへの要求と進捗だけを管理する。
@available(iOS 26.0, *)
final class DownloadScheduler: RepositoryContinuedDownload {
    private let scheduler = BGTaskScheduler.shared
    private var active: Session?

    // 同じ ID の再登録を避けるため、失敗時も含めて初回の結果を保持する。
    private lazy var registeredIdentifier: String? = {
        guard let bundle = Bundle.main.bundleIdentifier else {
            report("register missing bundle identifier")
            return nil
        }

        let identifier = "\(bundle).download.current"
        let registered = scheduler.register(forTaskWithIdentifier: identifier, using: .main) { [weak self] task in
            guard let session = self?.active, let continued = task as? BGContinuedProcessingTask else {
                task.setTaskCompleted(success: false)
                return
            }

            session.start(continued)
        }

        guard registered else {
            // register は Bool のみを返し、NSError は提供しない。
            report("register=false")
            return nil
        }

        return identifier
    }()

    private func report(_ message: String) {
        Logger().error("DownloadScheduler \(message, privacy: .public)")
        FirebaseCrashReporter().record(name: "DownloadScheduler", message: message, addresses: [])
    }

    func submit(onStarted: @escaping () -> Void, onStopped: @escaping () -> Void) -> Bool {
        guard active == nil, UIApplication.shared.applicationState == .active,
              let identifier = registeredIdentifier else { return false }

        let request = BGContinuedProcessingTaskRequest(
            identifier: identifier,
            title: NSLocalizedString("download.title", comment: "Download title"),
            subtitle: NSLocalizedString("download.subtitle", comment: "Download status")
        )
        // 即時に開始できない場合は既に取得済みの UIKit の猶予を使う。
        request.strategy = .fail
        active = Session(onStarted: onStarted, onStopped: onStopped)

        do {
            try scheduler.submit(request)
            return true
        } catch {
            active = nil
            let failure = error as NSError
            report("submit domain=\(failure.domain) code=\(failure.code)")
            return false
        }
    }

    func update(units: Int32) {
        active?.completed = Int64(units)
    }

    func finish(isSuccessful: Bool) {
        guard let session = active else { return }

        active = nil
        if !session.hasStarted, let identifier = registeredIdentifier {
            scheduler.cancel(taskRequestWithIdentifier: identifier)
        }
        session.complete(success: isSuccessful)
    }

    /// 要求ごとに進捗と終了通知を管理する。
    private final class Session {
        private let onStarted: () -> Void
        private let onStopped: () -> Void
        private var task: BGContinuedProcessingTask?
        private(set) var hasStarted = false
        private var ended = false
        var completed: Int64 = 0 {
            didSet { task?.progress.completedUnitCount = completed }
        }

        init(onStarted: @escaping () -> Void, onStopped: @escaping () -> Void) {
            self.onStarted = onStarted
            self.onStopped = onStopped
        }

        func start(_ task: BGContinuedProcessingTask) {
            guard !ended, !hasStarted else {
                task.setTaskCompleted(success: false)
                return
            }

            self.task = task
            hasStarted = true
            task.progress.totalUnitCount = 1000
            task.progress.completedUnitCount = completed
            task.expirationHandler = { [weak self] in
                DispatchQueue.main.async { self?.stop() }
            }
            onStarted()
        }

        private func stop() {
            guard !ended else { return }

            complete(success: false)
            onStopped()
        }

        func complete(success: Bool) {
            guard !ended else { return }

            ended = true
            if let task {
                task.expirationHandler = nil
                if success {
                    task.progress.completedUnitCount = task.progress.totalUnitCount
                }
                task.setTaskCompleted(success: success)
                self.task = nil
            }
        }
    }
}
