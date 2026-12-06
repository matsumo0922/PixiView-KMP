package me.matsumo.fanbox.core.repository.diagnostic

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fankt.fanbox.FanboxCookieStorage

/**
 * FANBOX の Proof-of-Possession（PoP）の手順を試し、結果を公開の Issue に貼れる文字列にまとめる。
 *
 * 支援中の投稿の `post.info` が PoP を求める 403 を返す場合だけ、使い捨ての鍵で
 * `pop.createChallenge` と `pop.registerKey` を実行し、同じ投稿を取得し直す。
 * 結果には Cookie・CSRF token・challenge・署名・投稿 ID の値を含めない。
 */
class PopDiagnosticRepository(
    private val cookieStorage: FanboxCookieStorage,
    private val fanboxRepository: FanboxRepository,
    private val pixiViewConfig: PixiViewConfig,
    private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun run(): String = withContext(ioDispatcher) {
        HttpClient {
            expectSuccess = false
            followRedirects = false
        }.use { client ->
            PopProbeSession(
                client = client,
                cookies = cookieStorage.snapshot().associate { it.name to it.value }.toMutableMap(),
                csrfToken = fanboxRepository.csrfToken.first().orEmpty(),
                config = pixiViewConfig,
            ).run()
        }
    }
}

private class PopProbeSession(
    private val client: HttpClient,
    private val cookies: MutableMap<String, String>,
    private val csrfToken: String,
    private val config: PixiViewConfig,
) {
    private val report = StringBuilder()
    private var stepNumber = 0

    suspend fun run(): String {
        report.appendLine("PixiView PoP diagnostic")
        report.appendLine("app=${config.versionName} (${config.versionCode}), os=${config.platform} ${config.platformVersion}")
        report.appendLine("csrf=${if (csrfToken.isEmpty()) "missing" else "present"}, cookies=${cookies.keys.sorted()}")

        runCatching { probe() }.onFailure { report.appendLine("aborted: ${it::class.simpleName}: ${it.message}") }

        return report.toString()
    }

    private suspend fun probe() {
        val supporting = call(HttpMethod.Get, "post.listSupporting?limit=1")
        val postId = supporting.json
            ?.get("body")
            ?.jsonObject
            ?.get("items")
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("id")
            ?.jsonPrimitive
            ?.content

        if (postId == null) {
            report.appendLine("stop: no supported post to test")
            return
        }

        val before = call(HttpMethod.Get, "post.info?postId=$postId", label = "post.info (before)", maxDepth = 2)
        val errorCode = before.json?.get("error")?.jsonPrimitive?.content

        if (before.status != 403 || errorCode?.startsWith("pop_") != true) {
            report.appendLine("stop: post.info did not require PoP")
            return
        }

        registerKey()
        call(HttpMethod.Get, "post.info?postId=$postId", label = "post.info (after)", maxDepth = 2)
    }

    private suspend fun registerKey() {
        val challengeResponse = call(HttpMethod.Post, "pop.createChallenge")
        val challenge = challengeResponse.json
            ?.get("body")
            ?.jsonObject
            ?.get("challenge")
            ?.jsonPrimitive
            ?.content ?: error("challenge not found")

        val key = generatePopProbeKey()

        // WebCrypto に合わせ、challenge の各文字のコードを 1 バイトとして署名する。
        val message = ByteArray(challenge.length) { index -> challenge[index].code.toByte() }
        val signature = derToRawEcdsaSignature(key.signDer(message)).toBase64Url()

        val body = buildJsonObject {
            putJsonObject("publicKey") {
                put("crv", "P-256")
                put("ext", true)
                putJsonArray("key_ops") { add("verify") }
                put("kty", "EC")
                put("x", key.xCoordinate.toBase64Url())
                put("y", key.yCoordinate.toBase64Url())
            }
            put("signature", signature)
            put("returnTo", "https://www.fanbox.cc/")
        }

        call(HttpMethod.Post, "pop.registerKey", body = body)
    }

    private suspend fun call(
        method: HttpMethod,
        path: String,
        label: String = path.substringBefore('?'),
        body: JsonObject? = null,
        maxDepth: Int = 4,
    ): ProbeResponse {
        val response = client.request("https://api.fanbox.cc/$path") {
            this.method = method
            header("origin", "https://www.fanbox.cc")
            header("referer", "https://www.fanbox.cc/")
            header("user-agent", USER_AGENT)
            header("cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })

            if (method == HttpMethod.Post) header("x-csrf-token", csrfToken)
            if (body != null) {
                header("content-type", "application/json")
                setBody(body.toString())
            }
        }

        val text = response.bodyAsText()
        val setCookieNames = response.headers.getAll("set-cookie").orEmpty().map { setCookie ->
            val pair = setCookie.substringBefore(';')
            cookies[pair.substringBefore('=')] = pair.substringAfter('=')
            pair.substringBefore('=')
        }

        stepNumber++
        report.appendLine("$stepNumber. ${method.value} $label -> ${response.status.value} ${redactForDiagnostic(text, maxDepth)}")
        if (setCookieNames.isNotEmpty()) report.appendLine("   set-cookie=$setCookieNames")

        val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()

        return ProbeResponse(response.status.value, json)
    }

    private class ProbeResponse(val status: Int, val json: JsonObject?)

    companion object {
        // fankt が FANBOX へ送る User-Agent と揃え、アプリの通信と同じ条件で試す。
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }
}
