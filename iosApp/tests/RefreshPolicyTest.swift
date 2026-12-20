import Foundation

/// swiftc iosApp/iosApp/RefreshPolicy.swift iosApp/tests/RefreshPolicyTest.swift -o /tmp/refresh-test
@main struct RefreshPolicyTest {
    @MainActor static func main() {
        var policy = RefreshPolicy(hours: 3, enabled: true)
        let now = Date(timeIntervalSince1970: 0)
        var pending: Date?
        func apply(_ action: RefreshPolicy.Action) {
            switch action {
            case .keep: break
            case .cancel: pending = nil
            case .schedule(let date): pending = date
            }
        }
        apply(policy.reconcile(now: now, pending: false))
        apply(policy.reconcile(now: now.addingTimeInterval(3600), pending: pending != nil))
        precondition(pending == now.addingTimeInterval(10800))
        policy.enabled = nil
        apply(policy.reconcile(now: now, pending: true))
        precondition(pending != nil)
        policy.hours = 6
        apply(policy.next(after: now))
        precondition(pending == now.addingTimeInterval(21600))
        policy.enabled = false
        apply(policy.reconcile(now: now, pending: true))
        precondition(pending == nil)

        var results: [Bool] = []
        let completion = RefreshCompletion { results.append($0) }
        completion.finish(false)
        completion.finish(true)
        precondition(results == [false])
    }
}
