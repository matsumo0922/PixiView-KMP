import GoogleMobileAds
import UIKit
import UserMessagingPlatform
import shared

/// 同意状態の更新と一度だけの SDK 初期化を独立して管理する。
@MainActor
final class AdConsent: @preconcurrency AdConsentBridge {
    static let shared = AdConsent()
    weak var controller: UIViewController?

    private let info = ConsentInformation.shared
    private var unlocked = false
    private var privileged = true
    private var started = false
    private var initialized = false
    private var phase = Phase.idle
    private var generation = 0
    private var timeout: Task<Void, Never>?
    private var retry: Task<Void, Never>?

    private enum Phase {
        case idle, updating, waiting, presenting, finished
    }

    var mayLoad: Bool {
        phase == .finished && !privileged && initialized && info.canRequestAds
    }

    func update(unlocked: Bool, privileged: Bool) {
        self.unlocked = unlocked
        self.privileged = privileged
        if privileged {
            // 購入前に開始した更新と提示待ちを無効にし、遅着した結果を次の更新と区別する。
            if phase == .updating || phase == .waiting {
                generation += 1
                timeout?.cancel()
                retry?.cancel()
                phase = .idle
            }
            publish()
            return
        }
        guard unlocked else { return }
        if phase == .idle {
            begin()
        } else {
            proceed()
        }
    }

    private func begin() {
        phase = .updating
        let request = generation
        publish()
        // 通信障害で通知の案内まで保留し続けない。表示済みの form は閉じるまで待つ。
        timeout = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 15_000_000_000)
            guard !Task.isCancelled, let self else { return }
            self.finish(reason: "timeout")
        }
        info.requestConsentInfoUpdate(with: RequestParameters()) { [weak self] error in
            Task { @MainActor in
                guard let self, self.phase == .updating, self.generation == request else { return }
                if let error {
                    print("Consent update failed (code=\((error as NSError).code))")
                    self.finish(reason: "update_error")
                    return
                }
                self.phase = .waiting
                self.proceed()
            }
        }
    }

    func proceed() {
        guard unlocked else { return }
        if phase == .finished {
            publish()
            return
        }
        guard phase == .waiting else { return }
        guard let controller = presenter else {
            retry?.cancel()
            retry = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 300_000_000)
                if !Task.isCancelled { self?.proceed() }
            }
            return
        }
        #if DEBUG
        print("Consent form required=\(info.consentStatus == .required)")
        #endif
        phase = .presenting
        timeout?.cancel()
        // IDFA 説明と ATT は AdMob で公開した UMP メッセージに一任する。
        let request = generation
        ConsentForm.loadAndPresentIfRequired(from: controller) { [weak self] error in
            Task { @MainActor in
                guard let self, self.phase == .presenting, self.generation == request else { return }
                self.finish(error)
            }
        }
    }

    var presenter: UIViewController? {
        guard unlocked, let controller, let scene = controller.viewIfLoaded?.window?.windowScene,
              scene.activationState == .foregroundActive, controller.presentedViewController == nil,
              !controller.isBeingDismissed, controller.transitionCoordinator == nil else { return nil }
        return controller
    }

    func privacyOptions() {
        guard unlocked, phase == .finished, let controller = presenter else { return }
        phase = .presenting
        publish()
        generation += 1
        let request = generation
        ConsentForm.presentPrivacyOptionsForm(from: controller) { [weak self] error in
            Task { @MainActor in
                guard let self, self.phase == .presenting, self.generation == request else { return }
                self.finish(error, trigger: "settings")
            }
        }
    }

    private func finish(_ error: Error? = nil, trigger: String = "startup", reason: String? = nil) {
        guard phase != .finished else { return }
        let result = reason ?? (error == nil ? "completed" : "form_error")
        InitHelperKt.reportConsent(trigger: trigger, result: result)
        timeout?.cancel()
        if let error {
            print("Consent form failed (code=\((error as NSError).code))")
        }
        #if DEBUG
        print("Consent complete, requests allowed=\(info.canRequestAds)")
        #endif
        phase = .finished
        publish()
    }

    private func publish() {
        ApplicationKt.updateAdPermission(
            ready: mayLoad,
            promptComplete: phase == .finished || (privileged && phase == .idle),
            optionsRequired: info.privacyOptionsRequirementStatus == .required
        )
        guard phase == .finished, unlocked, !privileged, info.canRequestAds, !started else { return }
        started = true
        MobileAds.shared.start { [weak self] _ in
            DispatchQueue.main.async {
                self?.initialized = true
                self?.publish()
            }
        }
    }
}
