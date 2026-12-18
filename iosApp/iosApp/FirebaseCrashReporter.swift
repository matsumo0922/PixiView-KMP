import FirebaseCrashlytics
import shared

final class FirebaseCrashReporter: CommonCrashReporter {
    func record(name: String, message: String, addresses: [KotlinLong]) {
        let exception = ExceptionModel(name: name, reason: message)
        exception.stackTrace = addresses.map { StackFrame(address: $0.uintValue) }
        Crashlytics.crashlytics().record(exceptionModel: exception)
    }

    func setKey(key: String, value: String) {
        Crashlytics.crashlytics().setCustomValue(value, forKey: key)
    }
}
