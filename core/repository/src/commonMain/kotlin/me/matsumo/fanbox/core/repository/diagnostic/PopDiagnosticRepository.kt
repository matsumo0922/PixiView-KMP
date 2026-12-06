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
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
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
 * 次の順に調べる。PoP を求められなかった場合は `pop.*` を呼ばず、セッションの状態を変えない。
 * 1. ログインの状態、ログインの WebView が開いた URL、直近に失敗した API の呼び出し
 * 2. 主な API と画像の取得（PoP の前）
 * 3. PoP を求められた場合だけ、Keystore の鍵で `pop.registerKey` または `pop.verifySignature`
 * 4. 直近に失敗した呼び出しのやり直し（アプリの通常の通信）と、主な API と画像の取得（PoP の後）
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

        return client.use { httpClient ->
            PopProbeSession(
                client = httpClient,
                cookies = diagnosticCookies,
                fanboxRepository = fanboxRepository,
                failureRecorder = failureRecorder,
                diagnosticDataStore = diagnosticDataStore,
                config = pixiViewConfig,
            ).run()
        }
    }
}

// 関数数: 診断の各手順を 1 か所に並べ、出力の順と手順の対応を追いやすくするため
@Suppress("TooManyFunctions")
private class PopProbeSession(
    private val client: HttpClient,
    private val cookies: DiagnosticCookieStorage,
    private val fanboxRepository: FanboxRepository,
    private val failureRecorder: FanboxFailureRecorder,
    private val diagnosticDataStore: DiagnosticDataStore,
    private val config: PixiViewConfig,
) {
    private val report = StringBuilder()
    private var csrfToken = ""
    private var popRequirement: PopRequirement? = null

    suspend fun run(): String {
        report.appendLine("PixiView PoP diagnostic v2")
        report.appendLine("app=${config.versionName} (${config.versionCode}), os=${config.platform} ${config.platformVersion}")

        guarded("context") { reportContext() }
        guarded("before") { checkEndpoints("before") }
        guarded("pop") { tryPop() }
        guarded("retry") { retryLastFailure() }
        guarded("after") { checkEndpoints("after") }

        return report.toString()
    }

    private suspend fun guarded(section: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Throwable) {
            report.appendLine("[$section] aborted: ${exception::class.simpleName}")
        }
    }

    private suspend fun reportContext() {
        report.appendLine("[context]")

        csrfToken = fanboxRepository.csrfToken.first().orEmpty()
        val csrfState = if (csrfToken.isNotEmpty()) "present" else refreshCsrfToken()

        report.appendLine("csrf=$csrfState, cookies=${cookies.names()}")
        report.appendLine("login-webview=${diagnosticDataStore.loginNavigations()}")
        report.appendLine("pop-key-registered-before=${diagnosticDataStore.isPopKeyRegistered()}")

        val failure = failureRecorder.lastFailure
        if (failure == null) {
            report.appendLine("last-failure=none")
            return
        }

        val ageSeconds = (Clock.System.now() - failure.recordedAt).inWholeSeconds
        val redirect = failure.redirectTo?.let(::scrubUrl)
        report.appendLine(
            "last-failure: endpoint=${failure.endpoint}, status=${failure.statusCode}, " +
                "error=${safeCode(failure.errorCode)}, redirectTo=$redirect, age=${ageSeconds}s",
        )

        noticePop(failure.statusCode, failure.errorCode, failure.redirectTo)
    }

    private suspend fun refreshCsrfToken(): String {
        runCatching { fanboxRepository.updateCsrfToken() }
        csrfToken = fanboxRepository.csrfToken.first().orEmpty()

        return if (csrfToken.isNotEmpty()) "refreshed" else "missing"
    }

    private suspend fun checkEndpoints(phase: String) {
        report.appendLine("[$phase]")

        val homepage = request(HttpMethod.Get, "https://www.fanbox.cc/")
        val isLoggedIn = Regex("\"userId\"\\s*:\\s*\"\\d+\"").containsMatchIn(homepage.body)
        report.appendLine("GET www / -> ${homepage.status}, loggedIn=$isLoggedIn")

        val supporting = api(HttpMethod.Get, "post.listSupporting?limit=1", label = "post.listSupporting")
        api(HttpMethod.Get, "post.listHome?limit=1", label = "post.listHome")
        api(HttpMethod.Get, "plan.listSupporting")
        api(HttpMethod.Get, "creator.listFollowing")
        api(HttpMethod.Get, "bell.countUnread")

        val postId = supporting.json?.let(::firstSupportedPostId)
        if (postId == null) {
            report.appendLine("post.info: skipped (no supported post)")
            return
        }

        val detail = api(HttpMethod.Get, "post.info?postId=$postId", label = "post.info")
        val imageUrl = detail.json?.let(::findFirstImageUrl)
        if (imageUrl == null) {
            report.appendLine("image: skipped (no image url)")
            return
        }

        val image = request(HttpMethod.Get, imageUrl)
        report.appendLine("GET image ${scrubUrl(imageUrl)} -> ${image.status}, type=${image.contentType}, bytes=${image.byteCount}")
    }

    private suspend fun tryPop() {
        report.appendLine("[pop]")

        val requirement = popRequirement
        if (requirement == null) {
            report.appendLine("skipped: PoP was not required")
            return
        }

        val stored = loadOrCreatePopProbeKey()
        val wasRegistered = diagnosticDataStore.isPopKeyRegistered()
        val canVerify = !stored.isCreated && wasRegistered
        val prefersVerify = requirement.errorCode == "pop_signature_required" || requirement.mode == "verify"
        val returnTo = requirement.redirectTo
            ?.let { queryValueOf(it, "return_to") }
            ?.decodeURLQueryComponent() ?: "https://www.fanbox.cc/"

        report.appendLine(
            "key=${if (stored.isCreated) "created" else "reused"}, registered-before=$wasRegistered, " +
                "prefers-verify=$prefersVerify, return-to=${scrubUrl(returnTo)}",
        )

        val first = if (prefersVerify && canVerify) PopStep.Verify else PopStep.Register
        val isFirstSucceeded = submitPop(first, stored.key, returnTo)

        // 1 回で判別できるよう、最初の手順が失敗したらもう一方も試し、サーバーがどちらを受け付けるかを記録する。
        if (!isFirstSucceeded) submitPop(first.other(), stored.key, returnTo)
    }

    private suspend fun submitPop(
        step: PopStep,
        key: PopProbeKey,
        returnTo: String,
    ): Boolean {
        val challenge = createChallenge() ?: return false

        // WebCrypto に合わせ、challenge の各文字のコードを 1 バイトとして署名する。
        val message = ByteArray(challenge.length) { index -> challenge[index].code.toByte() }
        val signature = derToRawEcdsaSignature(key.signDer(message)).toBase64Url()
        val body = buildPopBody(step, key, signature, returnTo)

        val response = api(HttpMethod.Post, step.path, body = body.toString())
        val isSucceeded = response.status in 200..299

        if (isSucceeded && step == PopStep.Register) diagnosticDataStore.setPopKeyRegistered(true)

        return isSucceeded
    }

    // Web 版は本文なしで送る。ヘッダーの付け方が違って拒否される場合に備え、失敗したら JSON の空 object でも試す。
    private suspend fun createChallenge(): String? {
        val withoutBody = api(HttpMethod.Post, "pop.createChallenge", label = "pop.createChallenge (no body)")
        val response = if (withoutBody.status in 200..299) {
            withoutBody
        } else {
            api(
                method = HttpMethod.Post,
                path = "pop.createChallenge",
                label = "pop.createChallenge ({})",
                body = "{}",
            )
        }

        val challenge = (response.json?.get("body") as? JsonObject)
            ?.get("challenge")
            ?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
        val isAscii = challenge?.all { char -> char.code < 128 }

        report.appendLine("challenge=${if (challenge == null) "missing" else "length ${challenge.length}, ascii=$isAscii"}")

        return challenge
    }

    private suspend fun retryLastFailure() {
        report.appendLine("[retry]")

        val failure = failureRecorder.lastFailure
        if (failure == null) {
            report.appendLine("skipped: no failure recorded")
            return
        }

        try {
            failure.retry()
            report.appendLine("${failure.endpoint} -> success")
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: FanboxException) {
            val root = exception.rawBody?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            report.appendLine(
                "${failure.endpoint} -> ${exception::class.simpleName}, status=${exception.statusCode}, " +
                    "error=${safeCode(root?.let(::errorCodeOf))}",
            )
        }
    }

    private suspend fun api(
        method: HttpMethod,
        path: String,
        label: String = path.substringBefore('?'),
        body: String? = null,
    ): ProbeResponse {
        val response = request(method, "https://api.fanbox.cc/$path", body)
        val isSuccess = response.status in 200..299
        val shown = redactForDiagnostic(response.body, maxDepth = if (isSuccess) 2 else 5)

        report.appendLine("${method.value} $label -> ${response.status} $shown")
        if (response.setCookies.isNotEmpty()) report.appendLine("  set-cookie=${response.setCookies}")
        if (!isSuccess) report.appendLine("  headers=${response.headerNames}")

        noticePop(response.status, response.json?.let(::errorCodeOf), response.json?.let(::redirectToOf))

        return response
    }

    private suspend fun request(
        method: HttpMethod,
        url: String,
        body: String? = null,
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
        val text = bytes.decodeToString()

        return ProbeResponse(
            status = response.status.value,
            body = text,
            byteCount = bytes.size,
            json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull(),
            contentType = response.headers["content-type"]?.substringBefore(';'),
            setCookies = response.headers
                .getAll("set-cookie")
                .orEmpty()
                .map(::describeSetCookie),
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
    ) {
        val isPopError = status == 403 && errorCode?.startsWith("pop_") == true

        if (!isPopError || popRequirement != null) return

        popRequirement = PopRequirement(
            errorCode = errorCode,
            redirectTo = redirectTo,
            mode = redirectTo?.let { queryValueOf(it, "mode") },
        )
    }

    private class PopRequirement(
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
        val setCookies: List<String>,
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

private fun errorCodeOf(root: JsonObject): String? = runCatching { root["error"]?.jsonPrimitive?.content }.getOrNull()

private fun redirectToOf(root: JsonObject): String? = runCatching {
    (root["body"] as? JsonObject)?.get("redirectTo")?.jsonPrimitive?.content
}.getOrNull()

private fun firstSupportedPostId(root: JsonObject): String? = runCatching {
    val items = (root["body"] as? JsonObject)?.get("items") as? JsonArray
    (items?.firstOrNull() as? JsonObject)?.get("id")?.jsonPrimitive?.content
}.getOrNull()

/** コードの形をした値だけをそのまま返し、それ以外は長さだけにする。 */
internal fun safeCode(value: String?): String? = when {
    value == null -> null
    Regex("^[a-z][a-z0-9_.-]{0,63}$").matches(value) -> value
    else -> "<other:${value.length}>"
}

/** post.info の応答から、最初の画像のサムネイルの URL を探す。 */
internal fun findFirstImageUrl(root: JsonObject): String? = runCatching {
    val post = (root["body"] as? JsonObject)?.get("post") as? JsonObject
    val body = post?.get("body") as? JsonObject
    val images = (body?.get("images") as? JsonArray)?.mapNotNull { it as? JsonObject }
        ?: (body?.get("imageMap") as? JsonObject)?.values?.mapNotNull { it as? JsonObject }

    images
        ?.firstOrNull()
        ?.let { it["thumbnailUrl"] ?: it["originalUrl"] }
        ?.jsonPrimitive
        ?.content
}.getOrNull()
