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
    private let failed: () -> Void

    private init(
        ad: any FullScreenPresentingAd,
        impression: @escaping () -> Void,
        closed: @escaping () -> Void,
        failed: @escaping () -> Void
    ) {
        self.ad = ad
        self.impression = impression
        self.closed = closed
        self.failed = failed
    }

    static func present(
        _ ad: any FullScreenPresentingAd,
        impression: @escaping () -> Void,
        closed: @escaping () -> Void,
        failed: (() -> Void)? = nil,
        show: (UIViewController) throws -> Void
    ) {
        guard current == nil, AdConsent.shared.mayLoad,
              let controller = AdConsent.shared.presenter,
              controller.view.window?.isKeyWindow == true,
              controller.view.window?.rootViewController?.presentedViewController == nil else {
            (failed ?? closed)()
            return
        }
        let session = FullScreenAd(ad: ad, impression: impression, closed: closed, failed: failed ?? closed)
        current = session
        ad.fullScreenContentDelegate = session
        do {
            try show(controller)
        } catch {
            session.finish(success: false)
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
        finish(success: false)
    }

    private func finish(success: Bool = true) {
        guard Self.current === self else { return }
        Self.current = nil
        ad.fullScreenContentDelegate = nil
        if success { closed() } else { failed() }
    }
}

@MainActor
private final class AdInventory<Ad> {
    private var ad: Ad?
    private var task: Task<Void, Never>?

    func load(loaded: @escaping () -> Void, failed: @escaping () -> Void, fetch: @escaping @MainActor () async throws -> Ad) {
        discard()
        guard AdConsent.shared.mayLoad else {
            failed()
            return
        }
        task = Task {
            do {
                let result = try await fetch()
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

    func take() -> Ad? {
        defer { ad = nil }
        return ad
    }

    func discard() {
        task?.cancel()
        task = nil
        ad = nil
    }
}

@MainActor
final class InterstitialPresenter: @preconcurrency UiInterstitialBridge {
    private let inventory = AdInventory<InterstitialAd>()

    func load(adUnitId: String, loaded: @escaping () -> Void, failed: @escaping () -> Void) {
        inventory.load(loaded: loaded, failed: failed) {
            try await InterstitialAd.load(with: adUnitId, request: Request())
        }
    }

    func present(impression: @escaping () -> Void, closed: @escaping () -> Void) {
        guard let ad = inventory.take() else {
            closed()
            return
        }
        FullScreenAd.present(ad, impression: impression, closed: closed) { controller in
            try ad.canPresent(from: controller)
            ad.present(from: controller)
        }
    }

    func discard() { inventory.discard() }
}

@MainActor
final class RewardPresenter: @preconcurrency UiRewardAdBridge {
    private let inventory = AdInventory<RewardedAd>()

    func load(unitId: String, loaded: @escaping () -> Void, failed: @escaping () -> Void) {
        inventory.load(loaded: loaded, failed: failed) {
            try await RewardedAd.load(with: unitId, request: Request())
        }
    }

    func present(
        host: any UiRewardHost,
        earned: @escaping () -> Void,
        dismissed: @escaping () -> Void,
        failed: @escaping () -> Void
    ) {
        guard let ad = inventory.take() else {
            failed()
            return
        }
        FullScreenAd.present(ad, impression: {}, closed: dismissed, failed: failed) { controller in
            try ad.canPresent(from: controller)
            ad.present(from: controller, userDidEarnRewardHandler: earned)
        }
    }

    func discard() { inventory.discard() }
}
