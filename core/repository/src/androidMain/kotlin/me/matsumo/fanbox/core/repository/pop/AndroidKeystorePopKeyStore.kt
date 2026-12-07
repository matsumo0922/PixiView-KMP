package me.matsumo.fanbox.core.repository.pop

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.aakira.napier.Napier
import me.matsumo.fankt.fanbox.pop.FanboxPopKey
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyStore
import me.matsumo.fankt.fanbox.pop.FanboxPopPublicKey
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * FANBOX の PoP の鍵を Android Keystore に保存する。
 *
 * 秘密鍵は Keystore の外へ出さない。診断用のアプリが使う別名（`pixiview_pop_probe`）とは分け、診断の鍵と混ざらないようにする。
 */
internal class AndroidKeystorePopKeyStore(
    private val alias: String = "pixiview_pop_key",
) : FanboxPopKeyStore {

    override suspend fun load(): FanboxPopKey? {
        val entry = keyStore().getEntry(alias, null) as? KeyStore.PrivateKeyEntry ?: return null

        return KeystorePopKey(
            publicKey = entry.certificate.publicKey as ECPublicKey,
            privateKey = entry.privateKey,
        )
    }

    override suspend fun create(): FanboxPopKey {
        // 壊れた entry を消せなくても、同じ別名で生成すれば置き換わるため、鍵の生成は続ける。
        runCatching { delete() }.onFailure { failure -> Napier.w(failure) { "Failed to delete the FANBOX PoP key before creating one." } }

        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()

        generator.initialize(spec)

        val keyPair = generator.generateKeyPair()

        return KeystorePopKey(
            publicKey = keyPair.public as ECPublicKey,
            privateKey = keyPair.private,
        )
    }

    override suspend fun delete() {
        val keyStore = keyStore()

        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
}

private class KeystorePopKey(
    publicKey: ECPublicKey,
    private val privateKey: PrivateKey,
) : FanboxPopKey {

    override val publicKey = FanboxPopPublicKey(
        x = publicKey.w.affineX.toFixedBytes(),
        y = publicKey.w.affineY.toFixedBytes(),
    )

    override suspend fun signDer(message: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA")

        signature.initSign(privateKey)
        signature.update(message)

        return signature.sign()
    }
}

// BigInteger は符号のための 0 を先頭に付け、上位の 0 を省くため、32 バイトに揃える。
internal fun BigInteger.toFixedBytes(): ByteArray {
    val bytes = toByteArray().takeLast(32).toByteArray()

    return ByteArray(32 - bytes.size) + bytes
}
