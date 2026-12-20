import GoogleMobileAds
import UIKit
import shared

final class BannerAdController: AdSlotController, BannerViewDelegate {
    var onHeight: ((Double) -> Void)?
    private var banner: BannerView?
    private var width: CGFloat = 0
    private var portrait = false

    override func viewDidLayoutSubviews() {
        let size = view.safeAreaLayoutGuide.layoutFrame
        let nextWidth = floor(size.width)
        let nextPortrait = view.window?.windowScene?.interfaceOrientation.isPortrait == true
        if width != nextWidth || portrait != nextPortrait {
            width = nextWidth
            portrait = nextPortrait
            reset()
        }
        super.viewDidLayoutSubviews()
        banner?.center = CGPoint(x: size.midX, y: view.bounds.midY)
    }

    override func load(_ request: Request) {
        guard width > 0 else { return }
        let size = currentOrientationAnchoredAdaptiveBanner(width: width)
        onHeight?(size.size.height)
        let banner = BannerView(adSize: size)
        self.banner = banner
        banner.rootViewController = self
        banner.adUnitID = BuildKonfig.shared.ADMOB_IOS_BANNER_AD_UNIT_ID
        banner.delegate = self
        view.addSubview(banner)
        banner.load(request)
    }

    override func clear() {
        banner?.delegate = nil
        banner?.removeFromSuperview()
        banner = nil
    }

    func bannerViewDidReceiveAd(_ bannerView: BannerView) {
        guard bannerView === banner else { return }
        received()
    }

    func bannerView(_ bannerView: BannerView, didFailToReceiveAdWithError error: Error) {
        guard bannerView === banner else { return }
        // 失敗したビューの自動更新と手動の再試行が重ならないようにする。
        clear()
        failed(error)
    }
}
