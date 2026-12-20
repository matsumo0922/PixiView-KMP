import GoogleMobileAds
import UIKit
import shared

/// SDK の delegate は弱参照のため、表示終了まで提示中の広告を保持する。
@MainActor
final class FullScreenAd: NSObject, FullScreenContentDelegate {
    private static var current: FullScreenAd?
    private let ad: any FullScreenPresentingAd
    private let impression: () -> Void
    private let closed: () -> Void

    private init(ad: any FullScreenPresentingAd, impression: @escaping () -> Void, closed: @escaping () -> Void) {
        self.ad = ad
        self.impression = impression
        self.closed = closed
    }

    static func present(
        _ ad: any FullScreenPresentingAd,
        impression: @escaping () -> Void,
        closed: @escaping () -> Void,
        show: (UIViewController) throws -> Void
    ) {
        guard current == nil, AdConsent.shared.mayLoad,
              let controller = AdConsent.shared.presenter,
              controller.view.window?.isKeyWindow == true,
              controller.view.window?.rootViewController?.presentedViewController == nil else {
            closed()
            return
        }
        let session = FullScreenAd(ad: ad, impression: impression, closed: closed)
        current = session
        ad.fullScreenContentDelegate = session
        do {
            try show(controller)
        } catch {
            session.finish()
        }
    }

    func adDidRecordImpression(_ ad: any FullScreenPresentingAd) {
        guard Self.current === self else { return }
        impression()
    }

    func adDidDismissFullScreenContent(_ ad: any FullScreenPresentingAd) {
        finish()
    }

    func ad(_ ad: any FullScreenPresentingAd, didFailToPresentFullScreenContentWithError error: Error) {
        print("Full screen ad presentation failed (code=\((error as NSError).code))")
        finish()
    }

    private func finish() {
        guard Self.current === self else { return }
        Self.current = nil
        ad.fullScreenContentDelegate = nil
        closed()
    }
}

@MainActor
final class InterstitialPresenter: @preconcurrency UiInterstitialBridge {
    private var ad: InterstitialAd?
    private var task: Task<Void, Never>?

    func load(adUnitId: String, loaded: @escaping () -> Void, failed: @escaping () -> Void) {
        discard()
        guard AdConsent.shared.mayLoad else {
            failed()
            return
        }
        task = Task {
            do {
                let result = try await InterstitialAd.load(with: adUnitId, request: Request())
                guard !Task.isCancelled else { return }
                guard AdConsent.shared.mayLoad else {
                    failed()
                    return
                }
                ad = result
                loaded()
            } catch {
                guard !Task.isCancelled else { return }
                print("Full screen ad load failed (code=\((error as NSError).code))")
                failed()
            }
        }
    }

    func present(impression: @escaping () -> Void, closed: @escaping () -> Void) {
        guard let ad else {
            closed()
            return
        }
        self.ad = nil
        FullScreenAd.present(ad, impression: impression, closed: closed) { controller in
            try ad.canPresent(from: controller)
            ad.present(from: controller)
        }
    }

    func discard() {
        task?.cancel()
        task = nil
        ad = nil
    }
}
