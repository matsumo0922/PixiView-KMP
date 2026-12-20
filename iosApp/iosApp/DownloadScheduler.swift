import BackgroundTasks
import UIKit
import shared

/// 実際の転送は Kotlin の待機列が所有する。システムへの要求と進捗だけを管理する。
@available(iOS 26.0, *)
final class DownloadScheduler: RepositoryContinuedDownload {
    private let scheduler = BGTaskScheduler.shared
    private var active: Session?

    func submit(onStarted: @escaping () -> Void, onStopped: @escaping () -> Void) -> Bool {
        guard active == nil, UIApplication.shared.applicationState == .active,
              let bundle = Bundle.main.bundleIdentifier else { return false }

        let identifier = "\(bundle).download.\(UUID().uuidString)"
        let session = Session(identifier: identifier, onStarted: onStarted, onStopped: onStopped)
        let registered = scheduler.register(forTaskWithIdentifier: identifier, using: .main) { [weak session] task in
            guard let session, let continued = task as? BGContinuedProcessingTask else {
                task.setTaskCompleted(success: false)
                return
            }

            session.start(continued)
        }

        guard registered else { return false }

        let request = BGContinuedProcessingTaskRequest(
            identifier: identifier,
            title: NSLocalizedString("download.title", comment: "Download title"),
            subtitle: NSLocalizedString("download.subtitle", comment: "Download status")
        )
        // 即時に開始できない場合は既に取得済みの UIKit の猶予を使う。
        request.strategy = .fail
        active = session

        do {
            try scheduler.submit(request)
            return true
        } catch {
            active = nil
            return false
        }
    }

    func update(units: Int32) {
        active?.completed = Int64(units)
    }

    func finish(isSuccessful: Bool) {
        guard let session = active else { return }

        active = nil
        if !session.hasStarted {
            scheduler.cancel(taskRequestWithIdentifier: session.identifier)
        }
        session.complete(success: isSuccessful)
    }

    /// 古い launch handler が次のリクエストを取得しないよう、登録ごとに寿命を分離する。
    private final class Session {
        let identifier: String
        private let onStarted: () -> Void
        private let onStopped: () -> Void
        private var task: BGContinuedProcessingTask?
        private(set) var hasStarted = false
        private var ended = false
        var completed: Int64 = 0 {
            didSet { task?.progress.completedUnitCount = completed }
        }

        init(identifier: String, onStarted: @escaping () -> Void, onStopped: @escaping () -> Void) {
            self.identifier = identifier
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
