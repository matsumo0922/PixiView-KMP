package me.matsumo.fanbox.core.repository.diagnostic

/** PoP の試行に使う ECDSA P-256 の鍵。 */
interface PopProbeKey {
    /** 公開鍵の x 座標（32 バイトの big-endian）。 */
    val xCoordinate: ByteArray

    /** 公開鍵の y 座標（32 バイトの big-endian）。 */
    val yCoordinate: ByteArray

    /** [data] を SHA-256 の ECDSA で署名し、DER 形式の署名を返す。 */
    fun signDer(data: ByteArray): ByteArray
}

/**
 * 端末の安全な保存先にある PoP の試行用の鍵。
 *
 * [isCreated] は今回の呼び出しで新しく作ったかを表す。鍵は取り出せない形で保存し、
 * 次の診断で同じ鍵による再検証を試せるよう残す。
 */
class StoredPopProbeKey(
    val key: PopProbeKey,
    val isCreated: Boolean,
)

/** 保存済みの PoP の試行用の鍵を読み込み、なければ作る。保存先がない platform では例外を投げる。 */
expect fun loadOrCreatePopProbeKey(): StoredPopProbeKey

/** 保存せずに PoP の試行用の鍵を作る。 */
expect fun generatePopProbeKey(): PopProbeKey
