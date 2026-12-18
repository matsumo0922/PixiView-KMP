import FirebaseAnalytics
import shared

final class FirebaseAnalyticsReporter: LogsAnalyticsReporter {
    func logEvent(name: String, parameters: [String: Any]) {
        Analytics.logEvent(name, parameters: parameters)
    }
}
