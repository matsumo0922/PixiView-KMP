import UIKit
import SwiftUI
import UserNotifications
import shared
import GoogleMobileAds
import FirebaseCore

@main
struct iOSApp: App {
    
    @UIApplicationDelegateAdaptor(PixiViewDelegate.self)
    private var appDelegate
    
    @Environment(\.scenePhase)
    private var scenePhase
    
    var body: some Scene {
        WindowGroup {
            GeometryReader { geo in
                ComposeViewController(
                    topSafeArea: Float(geo.safeAreaInsets.top),
                    bottomSafeArea: Float(geo.safeAreaInsets.bottom)
                )
                .edgesIgnoringSafeArea(.all)
                .onTapGesture {
                    UIApplication.shared.sendAction(
                        #selector(UIResponder.resignFirstResponder),
                        to: nil, from: nil, for: nil
                    )
                }
            }
        }
    }
}

@MainActor
class PixiViewDelegate: NSObject, UIApplicationDelegate, ObservableObject {
    private static var hasInitialized = false

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        guard !Self.hasInitialized else { return true }
        Self.hasInitialized = true

        FirebaseApp.configure()
        InitHelperKt.doInitCrashReporter(reporter: FirebaseCrashReporter())
        InitHelperKt.doInitAnalyticsReporter(reporter: FirebaseAnalyticsReporter())
        InitHelperKt.doInitNapier()

        if #available(iOS 26.0, *) {
            InitHelperKt.doInitContinuedDownload(bridge: DownloadScheduler())
        }

        InitHelperKt.doInitKoin()
        UNUserNotificationCenter.current().delegate = NotificationDelegate.shared
        NewContentScheduler.shared.register()

        return true
    }
}

class PixiViewSceneDelegate: NSObject, UIWindowSceneDelegate, ObservableObject {
    
    private static var startedAds = false

    func sceneDidBecomeActive(_ scene: UIScene) {
        NewContentScheduler.shared.activated()
        guard !Self.startedAds else { return }
        Self.startedAds = true
        GADMobileAds.sharedInstance().start { _ in
            DispatchQueue.main.async { ApplicationKt.markAdsReady() }
        }
    }

    var scene: UIWindowScene?
    var window: UIWindow?
    
    func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem) async -> Bool {
        scene = windowScene
        window = windowScene.keyWindow
        
        return true
    }
}

extension PixiViewDelegate {
    
    func application(
        _ application: UIApplication,
        configurationForConnecting connectingSceneSession: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        
        
        if let response = options.notificationResponse {
            NotificationDelegate.shared.receive(response)
        }

        let configuration = UISceneConfiguration(name: nil,sessionRole: connectingSceneSession.role)
        
        if connectingSceneSession.role == .windowApplication {
            configuration.delegateClass = PixiViewSceneDelegate.self
        }
        
        return configuration
    }
}

private final class NotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationDelegate()

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let isNewContent = notification.request.content.userInfo["pixiview"] as? String == "1"
        completionHandler(isNewContent ? [.list] : [])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        DispatchQueue.main.async {
            self.receive(response)
            completionHandler()
        }
    }

    @MainActor
    func receive(_ response: UNNotificationResponse) {
        let info = response.notification.request.content.userInfo
        guard response.actionIdentifier == UNNotificationDefaultActionIdentifier,
              info["pixiview"] as? String == "1",
              let event = info["eventId"] as? String, let id = UUID(uuidString: event),
              let kind = info["kind"] as? String, kind == "message" || kind == "post"
        else { return }

        let post = info["postId"] as? String ?? ""
        guard kind != "post" || !post.isEmpty else { return }

        PixiViewNavHost_iosKt.openNotification(
            eventId: id.uuidString,
            kind: kind,
            creatorId: info["creatorId"] as? String,
            postId: post
        )
    }
}
