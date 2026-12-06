package me.matsumo.fanbox.core.repository.diagnostic

import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.decodeURLQueryComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.datastore.DiagnosticDataStore
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fankt.fanbox.FanboxCookieStorage
import me.matsumo.fankt.fanbox.FanboxException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

/**
 * FANBOX の Proof-of-Possession（PoP）の状態を調べ、結果を公開の Issue に貼れる文字列にまとめる。
 *
 * 次の順に調べる。今の通信で PoP の 403 が再現しなかった場合は `pop.*` を呼ばず、セッションの状態を変えない。
 * 1. ログインの状態、ログインの WebView が開いた URL、直近に失敗した API の呼び出し
 * 2. 主な API、調べる投稿の `post.info` と画像、直近に失敗した取得処理のやり直し（PoP の前）
 * 3. PoP の 403 が再現した場合だけ、Keystore の鍵で `pop.registerKey` または `pop.verifySignature`
 * 4. 2 と同じ対象をもう一度（PoP の後）
 *
 * 結果には Cookie・CSRF token・challenge・署名・公開鍵・投稿 ID の値を含めない。
 * 1 回目の結果を保持し、画面を離れても診断を続け、再度呼ばれたときは同じ結果を返す。
 */
class PopDiagnosticRepository(
    private val cookieStorage: FanboxCookieStorage,
    private val fanboxRepository: FanboxRepository,
    private val failureRecorder: FanboxFailureRecorder,
    private val diagnosticDataStore: DiagnosticDataStore,
    private val pixiViewConfig: PixiViewConfig,
    ioDispatcher: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutex = Mutex()
    private var running: Deferred<String>? = null

    suspend fun run(): String {
        val deferred = mutex.withLock {
            running ?: scope.async { collect() }.also { running = it }
        }

        return deferred.await()
    }

    /** ログインの画面を開いたことを、URL の記録の区切りとして残す。 */
    suspend fun recordLoginStarted() {
        diagnosticDataStore.appendLoginNavigation(LOGIN_STARTED)
    }

    /** ログインの WebView が開いた URL を、識別子を伏せて記録する。 */
    suspend fun recordLoginNavigation(url: String?) {
        if (url.isNullOrBlank()) return

        diagnosticDataStore.appendLoginNavigation(scrubUrl(url))
    }

    private suspend fun collect(): String {
        val diagnosticCookies = DiagnosticCookieStorage(cookieStorage)
        val client = HttpClient {
            expectSuccess = false
            followRedirects = false
            install(HttpCookies) { storage = diagnosticCookies }
        }

        val previousReport = diagnosticDataStore.savedReport()
        val report = client.use { httpClient ->
            PopProbeSession(
                client = httpClient,
                cookies = diagnosticCookies,
                fanboxRepository = fanboxRepository,
                failure = failureRecorder.lastFailure,
                diagnosticDataStore = diagnosticDataStore,
                config = pixiViewConfig,
            ).run()
        }

        val limited = limitReport(report)
        diagnosticDataStore.saveReport(limited)

        // 前回の結果は、鍵の操作の後にアプリが終了して今回の条件が変わった場合に備えて添える。
        val previous = previousReport?.let { "\n[previous run]\n" + it.take(MAX_PREVIOUS_REPORT_LENGTH) }.orEmpty()

        return limitReport(limited + previous)
    }

    companion object {
        /** ログインの画面を開いたときに、URL の記録へ入れる区切り。 */
        const val LOGIN_STARTED = "--- login started"

        private const val MAX_PREVIOUS_REPORT_LENGTH = 8_000
    }
}

// 関数数: 診断の各手順を 1 か所に並べ、出力の順と手順の対応を追いやすくするため
@Suppress("TooManyFunctions")
private class PopProbeSession(
    private val client: HttpClient,
    private val cookies: DiagnosticCookieStorage,
    private val fanboxRepository: FanboxRepository,
    private val failure: RecordedFanboxFailure?,
    private val diagnosticDataStore: DiagnosticDataStore,
    private val config: PixiViewConfig,
) {
    private val report = StringBuilder()
    private val summary = linkedMapOf<String, String>()
    private var csrfToken = ""
    private var popRequirement: PopRequirement? = null
    private var targetPostId: String? = null
    private var targetImageUrl: String? = null
    private var isTargetObserved = false

    suspend fun run(): String {
        guarded("context") { reportContext() }
        checkEndpoints("before")
        guarded("pop") { tryPop() }
        if (popRequirement != null) checkEndpoints("after")

        return render()
    }

    // 出力の上限で末尾が切れても結論が残るよう、要約を先頭に置く。
    private fun render(): String = buildString {
        appendLine("PixiView PoP diagnostic v4")
        appendLine("app=${config.versionName} (${config.versionCode}), os=${config.platform} ${config.platformVersion}")
        appendLine("summary: " + summary.entries.joinToString(", ") { "${it.key}=${it.value}" })
        append(report)
    }

    private suspend fun saveCheckpoint(label: String) {
        diagnosticDataStore.saveReport(limitReport(render() + "(checkpoint: $label)\n"))
    }

    private suspend fun guarded(label: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Throwable) {
            report.appendLine("$label: error ${exception::class.simpleName}")
        }
    }

    private suspend fun reportContext() {
        report.appendLine("[context]")

        csrfToken = fanboxRepository.csrfToken.first().orEmpty()
        val csrfState = if (csrfToken.isNotEmpty()) "present" else refreshCsrfToken()

        report.appendLine("csrf=$csrfState, cookies=${cookies.names()}")

        val navigations = diagnosticDataStore.loginNavigations()
        val lastLogin = navigations.takeLastWhile { it != PopDiagnosticRepository.LOGIN_STARTED }
        val isPopPageObserved = lastLogin.any { "/pop" in it }
        report.appendLine("login-webview(last attempt)=$lastLogin")
        report.appendLine("login-webview-pop-page-observed=$isPopPageObserved, login-attempts=${navigations.count { it == PopDiagnosticRepository.LOGIN_STARTED }}")
        report.appendLine("diagnostic-key-registered-before=${diagnosticDataStore.isPopKeyRegistered()}")

        if (failure == null) {
            report.appendLine("last-failure=none")
            return
        }

        val ageSeconds = (Clock.System.now() - failure.recordedAt).inWholeSeconds
        val target = when (failure.target) {
            is DiagnosticTarget.PostDetail -> "post-detail"
            is DiagnosticTarget.HomePosts -> "home-posts"
            is DiagnosticTarget.SupportedPosts -> "supported-posts"
            null -> "not-retryable"
        }
        report.appendLine(
            "last-failure: endpoint=${failure.endpoint}, status=${failure.statusCode}, error=${errorCategoryOf(failure.errorCode)}, " +
                "redirectTo=${failure.redirectTo?.let(::scrubUrl)}, target=$target, age=${ageSeconds}s",
        )

        targetPostId = (failure.target as? DiagnosticTarget.PostDetail)?.postId
    }

    private suspend fun refreshCsrfToken(): String {
        runCatching { fanboxRepository.updateCsrfToken() }
        csrfToken = fanboxRepository.csrfToken.first().orEmpty()

        return if (csrfToken.isNotEmpty()) "refreshed" else "missing"
    }

    private suspend fun checkEndpoints(phase: String) {
        report.appendLine("[$phase]")

        guarded("www /") { checkLoginState() }
        guarded("post.listSupporting") { checkSupportedPosts() }
        guarded("post.listHome") { api(HttpMethod.Get, "post.listHome?limit=1", label = "post.listHome") }
        guarded("plan.listSupporting") { api(HttpMethod.Get, "plan.listSupporting") }
        guarded("creator.listFollowing") { api(HttpMethod.Get, "creator.listFollowing") }
        guarded("bell.countUnread") { api(HttpMethod.Get, "bell.countUnread") }
        guarded("post.info") { checkTargetPost(phase) }
        guarded("image") { checkTargetImage(phase) }
        guarded("retry") { retryFailure(phase) }
    }

    private suspend fun checkLoginState() {
        val homepage = request(HttpMethod.Get, "https://www.fanbox.cc/")

        report.appendLine("GET www / -> ${homepage.status}, login=${loginStateOf(homepage.body)}")
    }

    private suspend fun checkSupportedPosts() {
        val supporting = api(HttpMethod.Get, "post.listSupporting?limit=1", label = "post.listSupporting")

        if (targetPostId != null) return

        targetPostId = supporting.json?.let(::firstSupportedPostId)
        report.appendLine("  target-post=${if (targetPostId == null) "none" else "first-supported"}")
    }

    private suspend fun checkTargetPost(phase: String) {
        val postId = targetPostId
        if (postId == null) {
            report.appendLine("post.info: skipped (no target post)")
            return
        }

        val detail = api(HttpMethod.Get, "post.info?postId=$postId", label = "post.info")
        summary["post.info-$phase"] = detail.status.toString()
        if (isDeterminate(detail.status)) isTargetObserved = true

        if (targetImageUrl == null) targetImageUrl = detail.json?.let(::findFirstImageUrl)
    }

    private suspend fun checkTargetImage(phase: String) {
        val imageUrl = targetImageUrl
        if (imageUrl == null) {
            report.appendLine("image: skipped (no image url yet)")
            return
        }

        val image = request(HttpMethod.Get, imageUrl, isBinary = true)
        report.appendLine("GET image ${scrubUrl(imageUrl)} -> ${image.status}, type=${image.contentType}, bytes=${image.byteCount}")
        summary["image-$phase"] = image.status.toString()

        if (image.status in 200..299) return

        report.appendLine("  body=${redactForDiagnostic(image.body)}")
        noticePop(image.status, image.json?.let(::errorCodeOf), image.json?.let(::redirectToOf), source = "image")
    }

    // 試し直すのは副作用のない取得処理だけ。アプリの通常の通信で試し、診断の通信との違いを判別できるようにする。
    private suspend fun retryFailure(phase: String) {
        val target = failure?.target
        if (target == null) {
            report.appendLine("retry: skipped (no retryable failure)")
            return
        }

        val scope = when (target) {
            is DiagnosticTarget.HomePosts -> if (target.cursor == null) "first-page" else "same-page"
            is DiagnosticTarget.SupportedPosts -> if (target.cursor == null) "first-page" else "same-page"
            is DiagnosticTarget.PostDetail -> "same-post"
        }

        val result = try {
            fanboxRepository.retryForDiagnostic(target)
            isTargetObserved = true
            "success"
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: FanboxException) {
            val root = exception.rawBody?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            val errorCode = root?.let(::errorCodeOf)

            noticePop(exception.statusCode, errorCode, root?.let(::redirectToOf), source = "retry")
            if (exception.statusCode?.let(::isDeterminate) == true) isTargetObserved = true
            "${exception::class.simpleName}(status=${exception.statusCode}, error=${errorCategoryOf(errorCode)})"
        }

        report.appendLine("retry ${failure.endpoint} ($scope, app client) -> $result")
        summary["retry-$phase"] = result
    }

    private suspend fun tryPop() {
        report.appendLine("[pop]")

        val requirement = popRequirement
        if (requirement == null) {
            // 調べる投稿の結果を判定できなかった場合（通信の失敗・5xx・429・未実行）は、PoP が要らないとは言えない。
            val decision = if (isTargetObserved) "not-required" else "inconclusive"
            report.appendLine("skipped: pop=$decision")
            summary["pop"] = decision
            return
        }

        summary["pop-required-by"] = "${requirement.source}/${requirement.errorCode}"

        val stored = loadOrCreatePopProbeKey()
        val wasRegistered = diagnosticDataStore.isPopKeyRegistered()
        val canVerify = !stored.isCreated && wasRegistered
        val prefersVerify = requirement.errorCode == "pop_signature_required" || requirement.mode == "verify"
        val returnTo = requirement.redirectTo
            ?.let { queryValueOf(it, "return_to") }
            ?.decodeURLQueryComponent() ?: "https://www.fanbox.cc/"

        report.appendLine(
            "required-by=${requirement.source}, error=${requirement.errorCode}, mode=${modeCategoryOf(requirement.mode)}, " +
                "key=${if (stored.isCreated) "created" else "reused"}, can-verify=$canVerify, return-to=${scrubUrl(returnTo)}",
        )

        val first = if (prefersVerify && canVerify) PopStep.Verify else PopStep.Register
        saveCheckpoint("before ${first.path}")
        val firstOutcome = submitPop(first, stored.key, returnTo)
        report.appendLine("${first.path}: $firstOutcome")
        summary[first.path] = firstOutcome.toString()
        saveCheckpoint("after ${first.path}")

        // 応答がもう一方の手順を求めた場合だけ進む。401・429 や未知の拒否で鍵の操作を重ねると、観測の条件が変わるため。
        val second = (firstOutcome as? PopOutcome.Rejected)
            ?.takeIf { it.status == 403 }
            ?.let { nextStepFor(first, it.errorCode) } ?: return
        val secondOutcome = submitPop(second, stored.key, returnTo)
        report.appendLine("${second.path}: $secondOutcome")
        summary[second.path] = secondOutcome.toString()
        saveCheckpoint("after ${second.path}")
    }

    private suspend fun submitPop(
        step: PopStep,
        key: PopProbeKey,
        returnTo: String,
    ): PopOutcome {
        val challenge = createChallenge() ?: return PopOutcome.ChallengeFailed

        // WebCrypto に合わせ、challenge の各文字のコードを 1 バイトとして署名する。
        val message = ByteArray(challenge.length) { index -> challenge[index].code.toByte() }
        val signature = derToRawEcdsaSignature(key.signDer(message)).toBase64Url()
        val body = buildPopBody(step, key, signature, returnTo)

        val response = api(HttpMethod.Post, step.path, body = body.toString())

        if (response.status !in 200..299) return PopOutcome.Rejected(response.status, response.json?.let(::errorCodeOf))
        if (step == PopStep.Register) diagnosticDataStore.setPopKeyRegistered(true)

        return PopOutcome.Accepted
    }

    // Web 版は本文なしで送る。本文の形式が違って拒否された場合（400・415）に限り、JSON の空 object でも試す。
    private suspend fun createChallenge(): String? {
        val withoutBody = api(HttpMethod.Post, "pop.createChallenge", label = "pop.createChallenge (no body)")
        val response = if (withoutBody.status == 400 || withoutBody.status == 415) {
            api(
                method = HttpMethod.Post,
                path = "pop.createChallenge",
                label = "pop.createChallenge ({})",
                body = "{}",
            )
        } else {
            withoutBody
        }

        if (response.status !in 200..299) {
            report.appendLine("  challenge=failed (status ${response.status})")
            return null
        }

        val challenge = ((response.json?.get("body") as? JsonObject)?.get("challenge") as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
        val isAscii = challenge?.all { char -> char.code < 128 }

        report.appendLine("  challenge=${if (challenge == null) "missing" else "length ${challenge.length}, ascii=$isAscii"}")

        return challenge
    }

    private suspend fun api(
        method: HttpMethod,
        path: String,
        label: String = path.substringBefore('?'),
        body: String? = null,
    ): ProbeResponse {
        val response = request(method, "https://api.fanbox.cc/$path", body = body)
        val isPopCall = path.startsWith("pop.")
        val isSuccess = response.status in 200..299

        // 成功した取得処理は status だけを出し、投稿や利用者の情報を含む応答の構造を出さない。
        val shown = if (isSuccess && !isPopCall) "" else " ${redactForDiagnostic(response.body)}"
        report.appendLine("${method.value} $label -> ${response.status}$shown")
        if (!isSuccess) report.appendLine("  headers=${response.headerNames}")

        noticePop(response.status, response.json?.let(::errorCodeOf), response.json?.let(::redirectToOf), source = label)

        return response
    }

    private suspend fun request(
        method: HttpMethod,
        url: String,
        body: String? = null,
        isBinary: Boolean = false,
    ): ProbeResponse {
        val response: HttpResponse = client.request(url) {
            this.method = method
            header("origin", "https://www.fanbox.cc")
            header("referer", "https://www.fanbox.cc/")
            header("user-agent", USER_AGENT)

            if (method == HttpMethod.Post) header("x-csrf-token", csrfToken)
            if (body != null) setBody(TextContent(body, ContentType.Application.Json))
        }

        val bytes = response.readRawBytes()
        val contentType = response.headers["content-type"]?.substringBefore(';')
        val isText = !isBinary || contentType?.startsWith("image/") != true
        val text = if (isText) bytes.decodeToString() else ""
        val now = Clock.System.now().toEpochMilliseconds()
        val setCookies = response.headers
            .getAll("set-cookie")
            .orEmpty()
            .map { describeSetCookie(it, now) }

        if (setCookies.isNotEmpty()) report.appendLine("  set-cookie(${scrubUrl(url).substringBefore('?')})=$setCookies")

        return ProbeResponse(
            status = response.status.value,
            body = text,
            byteCount = bytes.size,
            json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull(),
            contentType = contentType,
            headerNames = response.headers
                .names()
                .map { it.lowercase() }
                .sorted(),
        )
    }

    private fun noticePop(
        status: Int?,
        errorCode: String?,
        redirectTo: String?,
        source: String = "retry",
    ) {
        val isPopError = status == 403 && errorCode in KNOWN_POP_ERRORS

        if (!isPopError || popRequirement != null) return

        popRequirement = PopRequirement(
            source = source,
            errorCode = errorCode,
            redirectTo = redirectTo,
            mode = redirectTo?.let { queryValueOf(it, "mode") },
        )
    }

    private class PopRequirement(
        val source: String,
        val errorCode: String?,
        val redirectTo: String?,
        val mode: String?,
    )

    private class ProbeResponse(
        val status: Int,
        val body: String,
        val byteCount: Int,
        val json: JsonObject?,
        val contentType: String?,
        val headerNames: List<String>,
    )

    companion object {
        // fankt が FANBOX へ送る User-Agent と揃え、アプリの通信と同じ条件で試す。
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }
}

/** PoP の手順の種類。 */
private enum class PopStep(val path: String) {
    Register("pop.registerKey"),
    Verify("pop.verifySignature"),
    ;

    fun other(): PopStep = if (this == Register) Verify else Register
}

/** PoP の手順の結果。 */
private sealed interface PopOutcome {
    data object ChallengeFailed : PopOutcome

    data object Accepted : PopOutcome

    data class Rejected(val status: Int, val errorCode: String?) : PopOutcome {
        override fun toString(): String = "Rejected(status=$status, error=${errorCategoryOf(errorCode)})"
    }
}

private val KNOWN_POP_ERRORS = setOf("pop_key_registration_required", "pop_signature_required")

/** 調べる対象について、PoP が要るかを判定できる status かを返す。通信の失敗・5xx・429 は判定できない。 */
private fun isDeterminate(status: Int): Boolean = status in 200..499 && status != 429

/** 拒否の応答が求める、もう一方の手順を返す。求めていない場合は null。 */
private fun nextStepFor(first: PopStep, errorCode: String?): PopStep? = when {
    first == PopStep.Verify && errorCode == "pop_key_registration_required" -> PopStep.Register
    first == PopStep.Register && errorCode == "pop_signature_required" -> PopStep.Verify
    else -> null
}

private fun buildPopBody(
    step: PopStep,
    key: PopProbeKey,
    signature: String,
    returnTo: String,
): JsonObject = buildJsonObject {
    if (step == PopStep.Register) {
        putJsonObject("publicKey") {
            put("crv", "P-256")
            put("ext", true)
            putJsonArray("key_ops") { add("verify") }
            put("kty", "EC")
            put("x", key.xCoordinate.toBase64Url())
            put("y", key.yCoordinate.toBase64Url())
        }
    }
    put("signature", signature)
    put("returnTo", returnTo)
}

private fun firstSupportedPostId(root: JsonObject): String? {
    val items = (root["body"] as? JsonObject)?.get("items") as? JsonArray
    val first = items?.firstOrNull() as? JsonObject

    return (first?.get("id") as? JsonPrimitive)?.content
}

/**
 * www.fanbox.cc のトップの HTML から、ログインの状態を `logged-in` / `guest` / `unknown` で返す。
 *
 * metadata は `meta[name=metadata]` の content に HTML の実体参照で埋め込まれているため、戻してから読む。
 */
internal fun loginStateOf(html: String): String {
    val content = Regex("<meta[^>]*name=\"metadata\"[^>]*content=(['\"])(.*?)\\1", RegexOption.DOT_MATCHES_ALL)
        .find(html)
        ?.groupValues
        ?.get(2)
        ?.replace("&quot;", "\"")
        ?.replace("&amp;", "&") ?: return "unknown"

    return when {
        Regex("\"userId\"\\s*:\\s*\"\\d+\"").containsMatchIn(content) -> "logged-in"
        Regex("\"userId\"\\s*:\\s*null").containsMatchIn(content) -> "guest"
        else -> "unknown"
    }
}

/**
 * 診断の出力を GitHub のコメントに貼れる長さに収める。
 *
 * 1 行は [MAX_LINE_LENGTH] 文字、全体は [MAX_REPORT_LENGTH] 文字までにする。
 */
internal fun limitReport(report: String): String {
    val lines = report
        .lineSequence()
        .map { line -> if (line.length <= MAX_LINE_LENGTH) line else line.take(MAX_LINE_LENGTH) + "…" }
        .joinToString("\n")

    return if (lines.length <= MAX_REPORT_LENGTH) lines else lines.take(MAX_REPORT_LENGTH) + "\n… (truncated)"
}

private const val MAX_LINE_LENGTH = 1_200
private const val MAX_REPORT_LENGTH = 30_000

/** post.info の応答から、最初の画像のサムネイルの URL を探す。 */
internal fun findFirstImageUrl(root: JsonObject): String? {
    val post = (root["body"] as? JsonObject)?.get("post") as? JsonObject
    val body = post?.get("body") as? JsonObject
    val images = (body?.get("images") as? JsonArray)?.mapNotNull { it as? JsonObject }
        ?: (body?.get("imageMap") as? JsonObject)?.values?.mapNotNull { it as? JsonObject }
    val image = images?.firstOrNull()
    val url = (image?.get("thumbnailUrl") ?: image?.get("originalUrl")) as? JsonPrimitive

    return url?.takeIf { it.isString }?.content
}
