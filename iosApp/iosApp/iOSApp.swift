import UIKit
import SwiftUI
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
        GADMobileAds.sharedInstance().start(completionHandler: nil)

        return true
    }
}

class PixiViewSceneDelegate: NSObject, UIWindowSceneDelegate, ObservableObject {
    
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
        
        
        let configuration = UISceneConfiguration(name: nil,sessionRole: connectingSceneSession.role)
        
        if connectingSceneSession.role == .windowApplication {
            configuration.delegateClass = PixiViewSceneDelegate.self
        }
        
        return configuration
    }
}
