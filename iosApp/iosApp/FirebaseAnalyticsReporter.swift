import FirebaseAnalytics
import shared

final class FirebaseAnalyticsReporter: LogsAnalyticsReporter {
    func configure(userId: String, properties: [String: String]) {
        Analytics.setUserID(userId)
        for (name, value) in properties {
            Analytics.setUserProperty(value, forName: name)
        }
    }

    func logEvent(name: String, parameters: [String: Any]) {
        Analytics.logEvent(name, parameters: parameters)
    }
}
