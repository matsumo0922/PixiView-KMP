package me.matsumo.fanbox.core.repository.diagnostic

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

actual fun generatePopProbeKey(): PopProbeKey {
    val generator = KeyPairGenerator.getInstance("EC")
    generator.initialize(ECGenParameterSpec("secp256r1"))

    val keyPair = generator.generateKeyPair()
    val publicKey = keyPair.public as ECPublicKey

    return object : PopProbeKey {
        override val xCoordinate: ByteArray = publicKey.w.affineX.toFixedBytes()
        override val yCoordinate: ByteArray = publicKey.w.affineY.toFixedBytes()

        override fun signDer(data: ByteArray): ByteArray {
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initSign(keyPair.private)
            signature.update(data)

            return signature.sign()
        }
    }
}

// BigInteger は先頭に符号のための 0 を付けたり、上位の 0 を省いたりするため、32 バイトに揃える。
private fun BigInteger.toFixedBytes(): ByteArray {
    val bytes = toByteArray().takeLast(32).toByteArray()

    return ByteArray(32 - bytes.size) + bytes
}
