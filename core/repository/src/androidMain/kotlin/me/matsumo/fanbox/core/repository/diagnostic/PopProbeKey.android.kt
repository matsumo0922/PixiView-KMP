package me.matsumo.fanbox.core.repository.diagnostic

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

private const val ANDROID_KEY_STORE = "AndroidKeyStore"
private const val KEY_ALIAS = "pixiview_pop_probe"

actual fun loadOrCreatePopProbeKey(): StoredPopProbeKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
    val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.PrivateKeyEntry

    if (entry != null) {
        val keyPair = KeyPair(entry.certificate.publicKey, entry.privateKey)
        return StoredPopProbeKey(key = keyPair.toPopProbeKey(), isCreated = false)
    }

    val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEY_STORE)
    val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        .setDigests(KeyProperties.DIGEST_SHA256)
        .build()
    generator.initialize(spec)

    return StoredPopProbeKey(key = generator.generateKeyPair().toPopProbeKey(), isCreated = true)
}

actual fun generatePopProbeKey(): PopProbeKey {
    val generator = KeyPairGenerator.getInstance("EC")
    generator.initialize(ECGenParameterSpec("secp256r1"))

    return generator.generateKeyPair().toPopProbeKey()
}

private fun KeyPair.toPopProbeKey(): PopProbeKey {
    val publicKey = public as ECPublicKey
    val privateKey: PrivateKey = private

    return object : PopProbeKey {
        override val xCoordinate: ByteArray = publicKey.w.affineX.toFixedBytes()
        override val yCoordinate: ByteArray = publicKey.w.affineY.toFixedBytes()

        override fun signDer(data: ByteArray): ByteArray {
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initSign(privateKey)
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
