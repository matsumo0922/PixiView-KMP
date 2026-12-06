package me.matsumo.fanbox.core.repository.diagnostic

import io.ktor.http.Cookie
import io.ktor.http.Url
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PoP の試行で使う署名の変換と、診断結果の秘匿を検証するテスト。 */
class PopProbeFormatTest {

    // WebCrypto と同じ r‖s 形式の署名が、生成した公開鍵で検証できることを確かめる。
    @Test
    fun rawSignatureVerifiesWithPublicKeyCoordinates() {
        val key = generatePopProbeKey()
        val message = "challenge-value".encodeToByteArray()

        val raw = derToRawEcdsaSignature(key.signDer(message))

        val verifier = Signature.getInstance("SHA256withECDSAinP1363Format")
        verifier.initVerify(publicKeyOf(key))
        verifier.update(message)

        assertEquals(64, raw.size)
        assertEquals(32, key.xCoordinate.size)
        assertEquals(32, key.yCoordinate.size)
        assertTrue(verifier.verify(raw))
    }

    @Test
    fun derToRawEcdsaSignaturePadsShortComponentsAndDropsSignBytes() {
        val rComponent = ByteArray(33) { if (it == 0) 0 else 0x80.toByte() }
        val sComponent = ByteArray(31) { 0x01 }
        val der = byteArrayOf(0x30, (4 + rComponent.size + sComponent.size).toByte(), 0x02, rComponent.size.toByte()) + rComponent + byteArrayOf(0x02, sComponent.size.toByte()) + sComponent

        val raw = derToRawEcdsaSignature(der)

        assertEquals(ByteArray(32) { 0x80.toByte() }.toList(), raw.copyOfRange(0, 32).toList())
        assertEquals((byteArrayOf(0) + ByteArray(31) { 0x01 }).toList(), raw.copyOfRange(32, 64).toList())
    }

    @Test
    fun redactForDiagnosticKeepsErrorAndHidesSecrets() {
        val body = """{"error":"pop_key_registration_required","body":{"redirectTo":"https:\/\/www.fanbox.cc\/pop?mode=verify&token=abc","challenge":"secret"}}"""

        assertEquals(
            expected = "{error:\"pop_key_registration_required\", body:{redirectTo:\"https://www.fanbox.cc/pop?mode=verify&+1\", challenge:<str:6>}}",
            actual = redactForDiagnostic(body),
        )
    }

    // 投稿 ID などの数値、自由記述の文字列、画像 ID を key にした map は値を出さない。
    @Test
    fun redactForDiagnosticHidesIdentifiersAndFreeText() {
        val body = """{"id":12345,"imageId":123456,"message":"post 12345 is restricted","expiresIn":3600,"isRestricted":true,"imageMap":{"86dm2s8wtyK3UZWKAgC5WyyO":{"width":800}},"error":"tina1213"}"""

        val redacted = redactForDiagnostic(body)

        assertEquals(
            expected = "{id:<num>, <key>:<num>, message:<str:24>, expiresIn:3600, <key>:true, <key>:{<key>:{<key>:<num>}}, error:\"other\"}",
            actual = redacted,
        )
        assertFalse("12345" in redacted)
        assertFalse("123456" in redacted)
        assertFalse("tina1213" in redacted)
        assertFalse("86dm2s8wtyK3UZWKAgC5WyyO" in redacted)
    }

    // 未知の key には動的な識別子が入りうるため出さない。
    @Test
    fun redactForDiagnosticHidesUnknownKeys() {
        val redacted = redactForDiagnostic("""{"body":{"alice":true}}""")

        assertEquals("{body:{<key>:true}}", redacted)
        assertFalse("alice" in redacted)
    }

    @Test
    fun cookieNameCategoryOfHidesUnknownNames() {
        assertEquals("FANBOXSESSID", cookieNameCategoryOf("FANBOXSESSID"))
        assertEquals("pop-candidate", cookieNameCategoryOf("pop_alice"))
        assertEquals("other", cookieNameCategoryOf("account_12345"))
        assertEquals("other", cookieNameCategoryOf("alice"))
    }

    // 本文の error と mode も、既知の値以外は区分にまとめる。
    @Test
    fun redactForDiagnosticCategorizesErrorAndMode() {
        val redacted = redactForDiagnostic("""{"error":"alice","body":{"mode":"alice"}}""")

        assertEquals("{error:\"other\", body:{mode:\"other\"}}", redacted)
        assertEquals("{reason:\"other\", status:\"failed\"}", redactForDiagnostic("""{"reason":"alice","status":"failed"}"""))
        assertFalse("alice" in redacted)
        assertEquals("pop_signature_required", errorCategoryOf("pop_signature_required"))
        assertEquals("other", errorCategoryOf("pop_alice"))
    }

    @Test
    fun modeCategoryOfKeepsOnlyKnownModes() {
        assertEquals("verify", modeCategoryOf("verify"))
        assertEquals("other", modeCategoryOf("alice"))
        assertNull(modeCategoryOf(null))
    }

    @Test
    fun redactForDiagnosticSummarizesArraysAndNonJson() {
        assertEquals("{items:[{id:<str:3>} ×2]}", redactForDiagnostic("""{"items":[{"id":"123"},{"id":"456"}]}"""))
        assertEquals("<non-json:9>", redactForDiagnostic("Forbidden"))
    }

    @Test
    fun scrubUrlHidesCreatorPostIdsQueryValuesAndFragment() {
        assertEquals(
            expected = "https://<creator>.fanbox.cc/posts/<seg>?mode=verify&return_to",
            actual = scrubUrl("https://someone.fanbox.cc/posts/12345?mode=verify&return_to=https%3A%2F%2Fwww.fanbox.cc%2F#token=secret"),
        )
        assertEquals("https://<host>/<seg>?+1", scrubUrl("https://example.com/AbC123?X-Token=1"))
        assertEquals("https://www.fanbox.cc/<seg>/posts", scrubUrl("https://www.fanbox.cc/lambda/posts"))
        assertEquals("https://www.fanbox.cc/pop?mode=other", scrubUrl("https://www.fanbox.cc/pop?mode=v2x"))
        assertEquals("https://www.fanbox.cc/<seg>/<seg>?mode=other&+1", scrubUrl("https://www.fanbox.cc/users/alice?mode=alice&alice"))
    }

    @Test
    fun scrubUrlHidesUnsupportedScheme() {
        assertEquals("<unsupported-scheme>", scrubUrl("alice-device://www.fanbox.cc/pop"))
    }

    // 最初の :// より前を scheme とみなさず、相対 URL の query の値を出さない。
    @Test
    fun scrubUrlHandlesRelativeUrl() {
        val scrubbed = scrubUrl("/pop?token=secret&returnTo=https://www.fanbox.cc/")

        assertEquals("/pop?returnTo&+1", scrubbed)
        assertFalse("secret" in scrubbed)
    }

    @Test
    fun queryValueOfReturnsRawValue() {
        assertEquals(
            expected = "https%3A%2F%2Fwww.fanbox.cc%2F",
            actual = queryValueOf("https://www.fanbox.cc/pop?return_to=https%3A%2F%2Fwww.fanbox.cc%2F", "return_to"),
        )
        assertNull(queryValueOf("https://www.fanbox.cc/pop", "mode"))
    }

    @Test
    fun describeSetCookieOmitsValueAndIdentifiers() {
        val described = describeSetCookie(
            header = "pop_verified=abcdef; Max-Age=86400; Domain=.fanbox.cc; Path=/posts/123456; Secure; HttpOnly; SameSite=Lax",
            nowEpochMilliseconds = 0,
        )

        assertEquals("pop-candidate(set, maxAge=86400s, domain=fanbox.cc, path=limited, secure, httpOnly, sameSite=Lax)", described)
        assertFalse("abcdef" in described)
        assertFalse("123456" in described)
        assertEquals(
            expected = "other(set, session, host-only, path=root, sameSite=other)",
            actual = describeSetCookie(header = "account_12345=v; SameSite=alice", nowEpochMilliseconds = 0),
        )
    }

    @Test
    fun isAcceptableRejectsUnrelatedDomains() {
        val api = Url("https://api.fanbox.cc/post.info")

        assertTrue(isAcceptable(api, Cookie(name = "a", value = "1", domain = ".fanbox.cc")))
        assertTrue(isAcceptable(api, Cookie(name = "a", value = "1")))
        assertFalse(isAcceptable(api, Cookie(name = "a", value = "1", domain = "pixiv.net")))
        assertFalse(isAcceptable(api, Cookie(name = "a", value = "1", domain = "www.fanbox.cc")))
        assertFalse(isAcceptable(Url("https://example.com/"), Cookie(name = "a", value = "1")))
    }

    // fankt の認証済みの HTML と同じく、metadata は実体参照で埋め込まれている。
    @Test
    fun loginStateOfReadsEscapedMetadata() {
        val loggedIn = """<meta name="metadata" content='{&quot;context&quot;:{&quot;user&quot;:{&quot;userId&quot;:&quot;123&quot;}}}'>"""
        val guest = """<meta name="metadata" content='{&quot;context&quot;:{&quot;user&quot;:{&quot;userId&quot;:null}}}'>"""

        assertEquals("logged-in", loginStateOf(loggedIn))
        assertEquals("guest", loginStateOf(guest))
        assertEquals("unknown", loginStateOf("<html>error</html>"))
    }

    @Test
    fun limitReportCapsLinesAndTotal() {
        val longLine = "x".repeat(2_000)
        val limited = limitReport((1..40).joinToString("\n") { longLine })

        assertTrue(limited.lines().first().length <= 1_201)
        assertTrue(limited.length <= 30_000 + "\n… (truncated)".length)
        assertTrue(limited.endsWith("… (truncated)"))
    }

    @Test
    fun findFirstImageUrlReadsImagesAndImageMap() {
        val images = Json.parseToJsonElement("""{"body":{"post":{"body":{"images":[{"thumbnailUrl":"https://downloads.fanbox.cc/a.jpeg"}]}}}}""").jsonObject
        val imageMap = Json.parseToJsonElement("""{"body":{"post":{"body":{"imageMap":{"x":{"originalUrl":"https://downloads.fanbox.cc/b.jpeg"}}}}}}""").jsonObject

        assertEquals("https://downloads.fanbox.cc/a.jpeg", findFirstImageUrl(images))
        assertEquals("https://downloads.fanbox.cc/b.jpeg", findFirstImageUrl(imageMap))
    }

    private fun publicKeyOf(key: PopProbeKey): PublicKey {
        val parameters = AlgorithmParameters.getInstance("EC")
        parameters.init(ECGenParameterSpec("secp256r1"))

        val spec = ECPublicKeySpec(
            ECPoint(BigInteger(1, key.xCoordinate), BigInteger(1, key.yCoordinate)),
            parameters.getParameterSpec(ECParameterSpec::class.java),
        )

        return KeyFactory.getInstance("EC").generatePublic(spec)
    }
}
