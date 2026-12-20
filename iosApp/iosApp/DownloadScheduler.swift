import BackgroundTasks
import OSLog
import UIKit
import shared

/// 実際の転送は Kotlin の待機列が所有する。システムへの要求と進捗だけを管理する。
@available(iOS 26.0, *)
final class DownloadScheduler: RepositoryContinuedDownload {
    private let log = Logger(subsystem: Bundle.main.bundleIdentifier ?? "PixiView", category: "DownloadSession")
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

        log.info("DownloadSession register=true")
        return identifier
    }()

    private func report(_ message: String) {
        log.error("DownloadSession \(message, privacy: .public)")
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
        active = Session(log: log, onStarted: onStarted, onStopped: onStopped)

        do {
            try scheduler.submit(request)
            log.info("DownloadSession submit accepted")
            return true
        } catch {
            active = nil
            let failure = error as NSError
            report("submit domain=\(failure.domain) code=\(failure.code)")
            return false
        }
    }

    func update(units: Int64, processed: Int32, total: Int32) {
        active?.update(units: units, processed: processed, total: total)
    }

    func finish(isSuccessful: Bool) {
        guard let session = active else { return }

        active = nil
        if !session.hasStarted, let identifier = registeredIdentifier {
            log.info("DownloadSession cancel before launch")
            scheduler.cancel(taskRequestWithIdentifier: identifier)
        }
        session.complete(success: isSuccessful)
    }

    /// キューごとに進捗と終了通知を管理する。
    private final class Session {
        private let onStarted: () -> Void
        private let onStopped: () -> Void
        private var task: BGContinuedProcessingTask?
        private(set) var hasStarted = false
        private var ended = false
        private let log: Logger
        private var units: Int64 = 0
        private var processed: Int32 = 0
        private var total: Int32 = 0
        private var pendingUpdate: DispatchWorkItem?

        init(log: Logger, onStarted: @escaping () -> Void, onStopped: @escaping () -> Void) {
            self.log = log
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
            log.info("DownloadSession launch")
            publish(countChanged: true)
            task.expirationHandler = { [weak self] in
                DispatchQueue.main.async { self?.stop() }
            }
            onStarted()
        }

        func update(units: Int64, processed: Int32, total: Int32) {
            guard !ended, total > 0 else { return }

            let changed = self.total != total || self.processed != processed
            let saving = self.units % 1000 < 900 && units % 1000 >= 900
            self.units = units
            self.processed = processed
            self.total = total
            guard hasStarted else { return }

            if changed || saving {
                pendingUpdate?.cancel()
                pendingUpdate = nil
                publish(countChanged: changed)
            } else if pendingUpdate == nil {
                let work = DispatchWorkItem { [weak self] in
                    self?.pendingUpdate = nil
                    self?.publish(countChanged: false)
                }
                pendingUpdate = work
                DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(250), execute: work)
            }
        }

        private func publish(countChanged: Bool) {
            guard let task, total > 0 else { return }

            task.progress.totalUnitCount = Int64(total) * 1000
            task.progress.completedUnitCount = min(units, task.progress.totalUnitCount - 1)
            if countChanged {
                let format = NSLocalizedString("download.count", comment: "Processed requests and total")
                task.updateTitle(task.title, subtitle: String.localizedStringWithFormat(format, processed, total))
                log.info("DownloadSession processed=\(self.processed) total=\(self.total)")
            }
        }

        private func stop() {
            guard !ended else { return }

            log.info("DownloadSession expiration")
            onStopped()
            complete(success: false)
        }

        func complete(success: Bool) {
            guard !ended else { return }

            ended = true
            pendingUpdate?.cancel()
            log.info("DownloadSession finish success=\(success) processed=\(self.processed) total=\(self.total)")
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
