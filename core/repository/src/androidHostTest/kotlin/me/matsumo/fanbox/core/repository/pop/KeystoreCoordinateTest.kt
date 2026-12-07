package me.matsumo.fanbox.core.repository.pop

import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertContentEquals

/**
 * Android Keystore の公開鍵の座標を、FANBOX に送る 32 バイトに揃える処理を検証するテスト。
 *
 * 長さがずれた座標で鍵を登録すると、FANBOX は登録した鍵で署名を検証できない。
 */
class KeystoreCoordinateTest {

    @Test
    fun coordinateWithSignByteDropsTheLeadingZero() {
        // 最上位 bit が立つ値は、BigInteger では符号のための 0x00 が付いて 33 バイトになる。
        val coordinate = ByteArray(32) { 0x81.toByte() }

        assertContentEquals(coordinate, BigInteger(1, coordinate).toFixedBytes())
    }

    @Test
    fun shortCoordinateIsPaddedWithLeadingZeros() {
        val coordinate = byteArrayOf(0x00) + ByteArray(31) { 0x01 }

        assertContentEquals(coordinate, BigInteger(1, coordinate).toFixedBytes())
    }

    @Test
    fun fullLengthCoordinateIsKeptAsIs() {
        val coordinate = ByteArray(32) { 0x7F }

        assertContentEquals(coordinate, BigInteger(1, coordinate).toFixedBytes())
    }
}
