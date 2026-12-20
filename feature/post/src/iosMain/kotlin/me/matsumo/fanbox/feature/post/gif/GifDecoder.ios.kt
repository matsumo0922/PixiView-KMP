package me.matsumo.fanbox.feature.post.gif

import coil3.decode.DecodeResult
import coil3.decode.Decoder
import okio.BufferedSource

/** GIF 以外は入力位置を変えずに Coil の標準デコーダーへ渡す。 */
internal actual val gifDecoderFactory: Decoder.Factory? = Decoder.Factory { result, _, _ ->
    val source = result.source.source()

    if (source.isGif()) Decoder { source.decodeGif() } else null
}

private fun BufferedSource.isGif(): Boolean {
    val signature = peek()

    if (!signature.request(6)) return false

    return signature.readUtf8(6) in listOf("GIF87a", "GIF89a")
}

private fun BufferedSource.decodeGif(): DecodeResult {
    val header = peek()

    header.skip(6)

    val width = header.readShortLe().toInt() and 0xffff
    val height = header.readShortLe().toInt() and 0xffff

    require(width > 0 && height > 0) { "Empty GIF" }

    // 4 バイト/画素で 1 枚 32 MiB、公開時の新旧画像と作業用 Bitmap の 3 枚で最大 96 MiB を見込む。
    require(width.toLong() * height <= 8L * 1024 * 1024) { "GIF dimensions too large" }

    // 圧縮データは Skia に渡すときにもコピーされるため、読み込み前に 32 MiB で制限する。
    require(!request(32L * 1024 * 1024 + 1)) { "GIF data too large" }

    return DecodeResult(
        image = GifImage(
            width = width,
            height = height,
            bytes = readByteArray(),
        ),
        isSampled = false,
    )
}
