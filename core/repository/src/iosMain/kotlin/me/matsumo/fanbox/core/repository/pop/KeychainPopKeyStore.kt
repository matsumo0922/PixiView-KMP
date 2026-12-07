package me.matsumo.fanbox.core.repository.pop

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import me.matsumo.fankt.fanbox.pop.FanboxPopKey
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyStore
import me.matsumo.fankt.fanbox.pop.FanboxPopPublicKey
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFErrorRefVar
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecKeyCopyPublicKey
import platform.Security.SecKeyCreateRandomKey
import platform.Security.SecKeyCreateSignature
import platform.Security.SecKeyRef
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrApplicationTag
import platform.Security.kSecAttrIsPermanent
import platform.Security.kSecAttrKeySizeInBits
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeECSECPrimeRandom
import platform.Security.kSecClass
import platform.Security.kSecClassKey
import platform.Security.kSecKeyAlgorithmECDSASignatureMessageX962SHA256
import platform.Security.kSecPrivateKeyAttrs
import platform.Security.kSecReturnRef
import platform.posix.int32_tVar

/**
 * FANBOX の PoP の鍵を iOS の Keychain に保存する。
 *
 * 秘密鍵は Keychain の外へ出さない。FANBOX の PoP は attestation を求めないため、Secure Enclave は使わない。
 * Secure Enclave はシミュレータで使えず、背景の処理で使う条件も狭いため。
 * 端末のロックを一度解除した後は背景でも使えるよう、`AfterFirstUnlockThisDeviceOnly` にする。
 */
@OptIn(ExperimentalForeignApi::class)
internal class KeychainPopKeyStore(private val tag: String = "me.matsumo.fanbox.pop-key") : FanboxPopKeyStore {

    override suspend fun load(): FanboxPopKey? = memScoped {
        val query = keyQuery()
        CFDictionaryAddValue(query, kSecReturnRef, kCFBooleanTrue)

        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, result.ptr)
        CFRelease(query)

        if (status == errSecItemNotFound) return@memScoped null
        check(status == errSecSuccess) { "SecItemCopyMatching failed: $status" }

        // SecItemCopyMatching が返した参照は、この鍵を使う間だけ保持する。PoP の手続きごとに 1 回だけ読むため、解放しない。
        KeychainPopKey(requireNotNull(result.value).reinterpret())
    }

    override suspend fun create(): FanboxPopKey = memScoped {
        delete()

        val tagData = tagData()
        val privateAttributes = mutableDictionary()
        CFDictionaryAddValue(privateAttributes, kSecAttrIsPermanent, kCFBooleanTrue)
        CFDictionaryAddValue(privateAttributes, kSecAttrApplicationTag, tagData)
        CFDictionaryAddValue(privateAttributes, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)

        val keySizeValue = alloc<int32_tVar>().apply { value = 256 }
        val keySize = CFNumberCreate(kCFAllocatorDefault, kCFNumberIntType, keySizeValue.ptr)
        val attributes = mutableDictionary()
        CFDictionaryAddValue(attributes, kSecAttrKeyType, kSecAttrKeyTypeECSECPrimeRandom)
        CFDictionaryAddValue(attributes, kSecAttrKeySizeInBits, keySize)
        CFDictionaryAddValue(attributes, kSecPrivateKeyAttrs, privateAttributes)

        val error = alloc<CFErrorRefVar>()
        val key = SecKeyCreateRandomKey(attributes, error.ptr)
        // dictionary は追加した値を retain するため、作った値は dictionary と一緒に解放する。
        listOf(attributes, privateAttributes, keySize, tagData).forEach { value -> value?.let(::CFRelease) }

        KeychainPopKey(checkNotNull(key) { "SecKeyCreateRandomKey failed" })
    }

    override suspend fun delete() {
        val query = keyQuery()
        val status = SecItemDelete(query)
        CFRelease(query)

        check(status == errSecSuccess || status == errSecItemNotFound) { "SecItemDelete failed: $status" }
    }

    private fun keyQuery(): CFMutableDictionaryRef {
        val tagData = tagData()
        val query = mutableDictionary()
        CFDictionaryAddValue(query, kSecClass, kSecClassKey)
        CFDictionaryAddValue(query, kSecAttrKeyType, kSecAttrKeyTypeECSECPrimeRandom)
        CFDictionaryAddValue(query, kSecAttrApplicationTag, tagData)
        tagData?.let(::CFRelease)

        return query
    }

    private fun tagData(): CFDataRef? = tag.encodeToByteArray().toCFData()
}

@OptIn(ExperimentalForeignApi::class)
private class KeychainPopKey(private val privateKey: SecKeyRef) : FanboxPopKey {

    override val publicKey: FanboxPopPublicKey = memScoped {
        val publicKeyRef = checkNotNull(SecKeyCopyPublicKey(privateKey)) { "SecKeyCopyPublicKey failed" }
        val error = alloc<CFErrorRefVar>()
        val representation = SecKeyCopyExternalRepresentation(publicKeyRef, error.ptr)
        CFRelease(publicKeyRef)

        // P-256 の公開鍵は ANSI X9.63 の非圧縮形式（0x04 ‖ x ‖ y、65 バイト）で返る。
        val bytes = checkNotNull(representation) { "SecKeyCopyExternalRepresentation failed" }.toByteArrayAndRelease()
        check(bytes.size == 65 && bytes[0] == 0x04.toByte()) { "Unexpected public key representation: ${bytes.size}" }

        FanboxPopPublicKey(x = bytes.copyOfRange(1, 33), y = bytes.copyOfRange(33, 65))
    }

    // kSecKeyAlgorithmECDSASignatureMessageX962SHA256 は、message の SHA-256 を DER 形式の署名にする。
    override suspend fun signDer(message: ByteArray): ByteArray = memScoped {
        val data = message.toCFData()
        val error = alloc<CFErrorRefVar>()
        val signature = SecKeyCreateSignature(privateKey, kSecKeyAlgorithmECDSASignatureMessageX962SHA256, data, error.ptr)
        data?.let(::CFRelease)

        checkNotNull(signature) { "SecKeyCreateSignature failed" }.toByteArrayAndRelease()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun mutableDictionary(): CFMutableDictionaryRef = checkNotNull(
    CFDictionaryCreateMutable(
        kCFAllocatorDefault,
        0,
        kCFTypeDictionaryKeyCallBacks.ptr,
        kCFTypeDictionaryValueCallBacks.ptr,
    ),
)

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toCFData(): CFDataRef? = usePinned { pinned ->
    CFDataCreate(kCFAllocatorDefault, pinned.addressOf(0).reinterpret(), size.convert())
}

@OptIn(ExperimentalForeignApi::class)
private fun CFDataRef.toByteArrayAndRelease(): ByteArray {
    val length = CFDataGetLength(this).toInt()
    val bytes = checkNotNull(CFDataGetBytePtr(this)).readBytes(length)
    CFRelease(this as CFTypeRef)

    return bytes
}
