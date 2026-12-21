import GoogleMobileAds
import UIKit
import shared

/// 表示中の枠に限って再試行し、画面から外れた枠の結果は受け取らない。
@MainActor
class AdSlotController: UIViewController {
    private var timer: Task<Void, Never>?
    private var failures = 0
    private var visible = false
    private var requested = false

    override func viewDidLoad() {
        super.viewDidLoad()
        NotificationCenter.default.addObserver(
            self, selector: #selector(refresh), name: UIScene.didActivateNotification, object: nil
        )
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        visible = true
        refresh()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        refresh()
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        visible = false
        reset()
    }

    func reset() {
        timer?.cancel()
        timer = nil
        requested = false
        failures = 0
        clear()
    }

    func clear() {}
    func load(_ request: Request) {}

    @objc private func refresh() {
        guard AdConsent.shared.mayLoad, visible, !requested, view.bounds.width > 0,
              let scene = view.window?.windowScene, scene.activationState == .foregroundActive else { return }
        requested = true
        let request = Request()
        request.scene = scene
        load(request)
    }

    func received() {
        failures = 0
        schedule(after: 50 * 60)
    }

    func failed(_ error: Error) {
        let code = (error as NSError).code
        print("Ad slot load failed (code=\(code))")
        guard code != 0, failures < 3 else { return }
        failures += 1
        schedule(after: 30 << (failures - 1))
    }

    private func schedule(after seconds: Int) {
        timer?.cancel()
        timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(seconds) * 1_000_000_000)
            guard !Task.isCancelled, let self else { return }
            self.clear()
            self.requested = false
            self.refresh()
        }
    }
}

final class NativeAdController: AdSlotController, NativeAdLoaderDelegate {
    private var loader: AdLoader?
    private var adView: NativeAdView?

    override func load(_ request: Request) {
        let loader = AdLoader(
            adUnitID: BuildKonfig.shared.ADMOB_IOS_NATIVE_AD_UNIT_ID,
            rootViewController: self, adTypes: [.native], options: nil
        )
        self.loader = loader
        loader.delegate = self
        loader.load(request)
    }

    override func clear() {
        loader?.delegate = nil
        loader = nil
        adView?.nativeAd = nil
        adView?.removeFromSuperview()
        adView = nil
    }

    func adLoader(_ adLoader: AdLoader, didFailToReceiveAdWithError error: Error) {
        guard loader === adLoader else { return }
        failed(error)
    }

    func adLoader(_ adLoader: AdLoader, didReceive nativeAd: NativeAd) {
        guard loader === adLoader else { return }
        guard let card = Bundle.main.loadNibNamed("NativeAdView", owner: nil)?.first as? NativeAdView,
              let headline = card.headlineView as? UILabel, let media = card.mediaView else {
            print("Native ad outlets unavailable")
            return
        }
        nativeAd.rootViewController = self
        headline.text = nativeAd.headline
        media.mediaContent = nativeAd.mediaContent
        (card.bodyView as? UILabel)?.text = nativeAd.body
        card.bodyView?.isHidden = nativeAd.body == nil
        (card.advertiserView as? UILabel)?.text = nativeAd.advertiser
        card.advertiserView?.isHidden = nativeAd.advertiser == nil
        (card.iconView as? UIImageView)?.image = nativeAd.icon?.image
        card.iconView?.isHidden = nativeAd.icon == nil
        (card.callToActionView as? UIButton)?.setTitle(nativeAd.callToAction, for: .normal)
        card.callToActionView?.isHidden = nativeAd.callToAction == nil
        card.callToActionView?.isUserInteractionEnabled = false
        card.frame = view.bounds
        card.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(card)
        adView = card
        card.layoutIfNeeded()
        card.nativeAd = nativeAd
        received()
    }
}
