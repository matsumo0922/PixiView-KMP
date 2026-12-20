package me.matsumo.fanbox.core.ui.ads

/** 投稿 1 件目の後、以降は 3 件ごとに広告を挟む。後続の投稿がない位置には挟まない。 */
class PostAdSlots(postCount: Int, private val hasPrivilege: Boolean) {
    // 先頭の投稿を除き、最大 3 件の各グループの前に広告を 1 件置く。
    val count = postCount + if (hasPrivilege) 0 else (postCount + 1) / 3

    /** 広告枠では null を返す。位置はヘッダーを除いた表示列の中で数える。 */
    fun postIndex(index: Int): Int? {
        if (hasPrivilege) return index
        if (index % 4 == 1) return null

        return index - (index + 2) / 4
    }
}
