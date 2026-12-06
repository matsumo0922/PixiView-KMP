package me.matsumo.fanbox.core.repository.diagnostic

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
            expected = "{error:\"pop_key_registration_required\", body:{redirectTo:\"https://www.fanbox.cc/pop?mode=verify&token\", challenge:<str:6>}}",
            actual = redactForDiagnostic(body),
        )
    }

    // 投稿 ID などの数値、自由記述の文字列、画像 ID を key にした map は値を出さない。
    @Test
    fun redactForDiagnosticHidesIdentifiersAndFreeText() {
        val body = """{"id":12345,"message":"post 12345 is restricted","expiresIn":3600,"isRestricted":true,"imageMap":{"86dm2s8wtyK3UZWKAgC5WyyO":{"width":800}}}"""

        val redacted = redactForDiagnostic(body)

        assertEquals(
            expected = "{id:<num>, message:<str:24>, expiresIn:3600, isRestricted:true, imageMap:{<key>:{width:<num>}}}",
            actual = redacted,
        )
        assertFalse("12345" in redacted)
        assertFalse("86dm2s8wtyK3UZWKAgC5WyyO" in redacted)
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
        assertEquals("https://<host>/<seg>?<name>", scrubUrl("https://example.com/AbC123?X-Token=1"))
        assertEquals("https://www.fanbox.cc/pop", scrubUrl("https://www.fanbox.cc/pop"))
    }

    @Test
    fun queryValueOfReturnsRawValue() {
        assertEquals("https%3A%2F%2Fwww.fanbox.cc%2F", queryValueOf("https://www.fanbox.cc/pop?return_to=https%3A%2F%2Fwww.fanbox.cc%2F", "return_to"))
        assertNull(queryValueOf("https://www.fanbox.cc/pop", "mode"))
    }

    @Test
    fun describeSetCookieOmitsValue() {
        val described = describeSetCookie("pop_verified=abcdef; Max-Age=86400; Domain=.fanbox.cc; Path=/; Secure; HttpOnly; SameSite=Lax")

        assertEquals("pop_verified(set, maxAge=86400, domain=.fanbox.cc, path=/, secure, httpOnly, sameSite=Lax)", described)
        assertFalse("abcdef" in described)
    }

    @Test
    fun safeCodeKeepsOnlyCodeShapedValues() {
        assertEquals("pop_signature_required", safeCode("pop_signature_required"))
        assertEquals("<other:12>", safeCode("Free text 1!"))
        assertNull(safeCode(null))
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
