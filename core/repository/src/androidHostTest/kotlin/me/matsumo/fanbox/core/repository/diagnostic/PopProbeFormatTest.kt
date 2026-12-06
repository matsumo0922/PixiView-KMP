package me.matsumo.fanbox.core.repository.diagnostic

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
            expected = "{error:\"pop_key_registration_required\", body:{redirectTo:\"https://www.fanbox.cc/pop?mode=verify&token\", challenge:<string:6>}}",
            actual = redactForDiagnostic(body),
        )
    }

    @Test
    fun redactForDiagnosticSummarizesArraysAndNonJson() {
        assertEquals("{items:[{id:<string:3>} ×2]}", redactForDiagnostic("""{"items":[{"id":"123"},{"id":"456"}]}"""))
        assertEquals("<non-json:9>", redactForDiagnostic("Forbidden"))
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
