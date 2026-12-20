import Foundation
import ImageIO
import OSLog
import UserNotifications
import shared

extension UNNotificationSettings {
    var permitsNewContent: Bool {
        switch authorizationStatus {
        case .authorized, .provisional, .ephemeral: return true
        default: return false
        }
    }
}

/// 1 回の定期確認で共有する通知権限と画像の取得時間。通知は checker から順番に届く。
final class SystemNoticePublisher: NoticePublisher {
    private let center = UNUserNotificationCenter.current()
    private let log = Logger(subsystem: Bundle.main.bundleIdentifier ?? "PixiView", category: "NewContent")
    private let sounds: Bool
    let authorized: Bool
    private var remaining: TimeInterval = 6
    private var cancelled = false
    private var delivery: Task<Void, Never>?

    init(settings: UNNotificationSettings) {
        NoticeAttachment.cleanUpExpiredFiles()
        authorized = settings.permitsNewContent
        sounds = settings.soundSetting == .enabled && settings.authorizationStatus != .provisional
    }

    @MainActor func cancel() {
        cancelled = true
        delivery?.cancel()
    }

    func publish(notice: LocalNotice, completion: @escaping (KotlinBoolean) -> Void) {
        Task { @MainActor in
            guard !self.cancelled else { return completion(KotlinBoolean(bool: false)) }
            self.delivery = Task { @MainActor in
                let accepted = await self.send(notice)
                completion(KotlinBoolean(bool: accepted))
            }
        }
    }

    @MainActor private func send(_ notice: LocalNotice) async -> Bool {
        let content = UNMutableNotificationContent()
        content.title = notice.title
        content.body = notice.body
        content.threadIdentifier = "new." + notice.kind
        content.sound = sounds && !notice.silent ? .default : nil
        var info = ["pixiview":"1", "eventId":UUID().uuidString, "kind":notice.kind]
        if notice.kind == "post" {
            info["postId"] = notice.identifier
            info["creatorId"] = notice.creatorId
        }
        content.userInfo = info
        let key = content.threadIdentifier + "." + notice.identifier
        let attachment = await thumbnail(notice.thumbnail)
        defer { attachment?.removeTemporaryFile() }
        if let attachment { content.attachments = [attachment.value] }
        guard !cancelled && authorized else { return false }

        do {
            try await center.add(UNNotificationRequest(identifier: key, content: content, trigger: nil))
        } catch {
            guard !cancelled, attachment != nil else {
                log.error("add failed code=\((error as NSError).code, privacy: .public)")
                return false
            }
            // OS が添付を受け付けない場合も同じ ID で文字だけを発行する。
            content.attachments = []
            do {
                try await center.add(UNNotificationRequest(identifier: key, content: content, trigger: nil))
            } catch {
                log.error("text add failed code=\((error as NSError).code, privacy: .public)")
                return false
            }
        }
        if cancelled {
            center.removePendingNotificationRequests(withIdentifiers: [key])
            center.removeDeliveredNotifications(withIdentifiers: [key])
        }
        return !cancelled
    }

    @MainActor private func thumbnail(_ raw: String?) async -> NoticeAttachment? {
        guard !cancelled, remaining > 0, let raw, let url = URL(string: raw), url.scheme == "https" else { return nil }
        let start = ProcessInfo.processInfo.systemUptime
        defer { remaining -= ProcessInfo.processInfo.systemUptime - start }
        do {
            return try await NoticeAttachment.fetch(url, timeout: min(2, remaining))
        } catch {
            log.info("thumbnail omitted code=\((error as NSError).code, privacy: .public)")
            return nil
        }
    }
}

/// OS が検証後に移動するまでのファイルを、共有対象外の一時領域に保持する。
private struct NoticeAttachment {
    let value: UNNotificationAttachment
    let file: URL

    static func fetch(_ url: URL, timeout: TimeInterval) async throws -> NoticeAttachment {
        var request = URLRequest(url: url)
        for field in ["Origin", "Referer"] {
            request.setValue("https://www.fanbox.cc", forHTTPHeaderField: field)
        }
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForResource = timeout
        config.httpShouldSetCookies = false
        config.urlCache = nil
        let session = URLSession(configuration: config)
        defer { session.invalidateAndCancel() }

        let start = ProcessInfo.processInfo.systemUptime
        let (bytes, response) = try await session.bytes(for: request)
        let limit = 4 * 1024 * 1024
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              response.expectedContentLength <= limit else { throw URLError(.badServerResponse) }
        var data = Data()
        for try await byte in bytes {
            guard data.count < limit else { throw URLError(.dataLengthExceedsMaximum) }
            if data.count % 16384 == 0 {
                try Task.checkCancellation()
                guard ProcessInfo.processInfo.systemUptime - start < timeout else { throw URLError(.timedOut) }
            }
            data.append(byte)
        }
        try Task.checkCancellation()
        guard ProcessInfo.processInfo.systemUptime - start < timeout else { throw URLError(.timedOut) }
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let type = CGImageSourceGetType(source) as String?,
              let ext = ["public.jpeg":"jpg","public.png":"png","com.compuserve.gif":"gif"][type],
              CGImageSourceGetStatus(source) == .statusComplete else { throw URLError(.cannotDecodeContentData) }

        let file = FileManager.default.temporaryDirectory
            .appendingPathComponent("pv-notice-" + UUID().uuidString).appendingPathExtension(ext)
        do {
            try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            let attachment = try UNNotificationAttachment(identifier: "cover", url: file)
            return NoticeAttachment(value: attachment, file: file)
        } catch {
            remove(file)
            throw error
        }
    }

    func removeTemporaryFile() { Self.remove(file) }

    // プロセス終了で後始末が中断された場合の残りを次の確認で回収する。
    static func cleanUpExpiredFiles() {
        do {
            let files = try FileManager.default.contentsOfDirectory(
                at: FileManager.default.temporaryDirectory, includingPropertiesForKeys: [.creationDateKey]
            )
            for file in files where file.lastPathComponent.hasPrefix("pv-notice-") {
                let created = try file.resourceValues(forKeys: [.creationDateKey]).creationDate
                if let created, created.timeIntervalSinceNow < -60 { remove(file) }
            }
        } catch {
            Logger().error("notice scan failed code=\((error as NSError).code, privacy: .public)")
        }
    }

    static func remove(_ file: URL) {
        do {
            try FileManager.default.removeItem(at: file)
        } catch CocoaError.fileNoSuchFile {
            // 通知センターが移動済み。
        } catch {
            Logger().error("notice cleanup failed code=\((error as NSError).code, privacy: .public)")
        }
    }
}
