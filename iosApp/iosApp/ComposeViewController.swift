import StoreKit
import UIKit
import SwiftUI
import GoogleMobileAds
import shared

struct ComposeViewController: UIViewControllerRepresentable {
    private static let imageLoaderSetup: Void = InitHelperKt.doInitCoil()

    private let topSafeArea: Float
    private let bottomSafeArea: Float

    init(topSafeArea: Float, bottomSafeArea: Float) {
        self.topSafeArea = topSafeArea
        self.bottomSafeArea = bottomSafeArea
    }

    func makeUIViewController(context: Context) -> UIViewController {
        _ = Self.imageLoaderSetup

        let requester = ReviewRequester()
        let controller = ApplicationKt.MainViewController(
            topSafeArea: topSafeArea,
            bottomSafeArea: bottomSafeArea,
            requestReview: { requester.request() },
            createBanner: { report in
                let banner = BannerAdController()
                banner.onHeight = { _ = report(KotlinDouble(value: $0)) }
                return banner
            },
            iosUis: makeUIs()
        )
        requester.controller = controller
        AdConsent.shared.controller = controller
        ApplicationKt.registerAdConsent(bridge: AdConsent.shared)
        return controller
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}

    private func makeUIs() -> [String: @convention(block)() -> UIViewController?] {
        return [
            "NativeAdView": { NativeAdController() },
        ]
    }
}

@MainActor
private final class ReviewRequester {
    weak var controller: UIViewController?

    func request() {
        // 開発ビルドでは OS が依頼のたびに評価ダイアログを表示するため、依頼しない
        #if !DEBUG
        guard let scene = controller?.viewIfLoaded?.window?.windowScene,
              scene.activationState == .foregroundActive else { return }

        if #available(iOS 16.0, *) {
            AppStore.requestReview(in: scene)
        } else {
            SKStoreReviewController.requestReview(in: scene)
        }
        #endif
    }
}
