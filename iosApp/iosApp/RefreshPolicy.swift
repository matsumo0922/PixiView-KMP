import Foundation

/// OS の予約は同じ ID で置換されるため、通常復帰で実行候補日を先送りしない。
struct RefreshPolicy {
    enum Action: Equatable {
        case keep
        case cancel
        case schedule(Date)
    }

    var hours: Int
    var enabled: Bool?

    func reconcile(now: Date, pending: Bool) -> Action {
        guard let enabled else { return .keep }
        guard enabled else { return .cancel }
        return pending ? .keep : next(after: now)
    }

    func next(after start: Date) -> Action {
        .schedule(start.addingTimeInterval(TimeInterval(hours) * 3600))
    }
}

/// 期限切れ・取消・通常完了の競合をメインスレッドで直列化する。
@MainActor final class RefreshCompletion {
    private var complete: ((Bool) -> Void)?
    var finished: Bool { complete == nil }

    init(_ complete: @escaping (Bool) -> Void) {
        self.complete = complete
    }

    func finish(_ success: Bool) {
        let callback = complete
        complete = nil
        callback?(success)
    }
}
