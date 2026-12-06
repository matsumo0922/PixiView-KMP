package me.matsumo.fanbox.core.repository.diagnostic

/**
 * PoP の試行に使う ECDSA P-256 の鍵。
 *
 * 診断の 1 回だけで使い捨てるため、端末の安全な保存先には置かずメモリ上にだけ持つ。
 */
interface PopProbeKey {
    /** 公開鍵の x 座標（32 バイトの big-endian）。 */
    val xCoordinate: ByteArray

    /** 公開鍵の y 座標（32 バイトの big-endian）。 */
    val yCoordinate: ByteArray

    /** [data] を SHA-256 の ECDSA で署名し、DER 形式の署名を返す。 */
    fun signDer(data: ByteArray): ByteArray
}

/** PoP の試行に使う鍵を生成する。生成できない platform では例外を投げる。 */
expect fun generatePopProbeKey(): PopProbeKey
