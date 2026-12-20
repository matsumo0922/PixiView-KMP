package me.matsumo.fanbox.feature.post.gif

import coil3.decode.Decoder

/** Android はアプリの ImageLoader に登録した GIF デコーダーを使用する。 */
internal actual val gifDecoderFactory: Decoder.Factory? = null
