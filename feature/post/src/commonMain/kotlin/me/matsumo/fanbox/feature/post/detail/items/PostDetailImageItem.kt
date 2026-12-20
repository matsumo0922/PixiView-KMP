package me.matsumo.fanbox.feature.post.detail.items

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.ui.extensition.SimmerPlaceHolder
import me.matsumo.fanbox.feature.post.gif.PostImagePreview
import me.matsumo.fanbox.feature.post.image.items.PostImageMenuDialog

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PostDetailImageItem(
    item: PostDetail.ImageItem,
    onClickImage: (PostDetail.ImageItem) -> Unit,
    onClickDownload: () -> Unit,
    onClickAllDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isShowMenu by remember { mutableStateOf(false) }
    var currentAspectRatio by remember(item.id) { mutableStateOf(item.aspectRatio) }

    PostImagePreview(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(currentAspectRatio)
            .combinedClickable(
                onClick = { onClickImage.invoke(item) },
                onLongClick = { isShowMenu = true },
            ),
        item = item,
        isViewer = false,
        loading = { SimmerPlaceHolder() },
        onAspectRatio = { ratio -> currentAspectRatio = ratio },
    )

    if (isShowMenu) {
        PostImageMenuDialog(
            onClickDownload = { onClickDownload.invoke() },
            onClickAllDownload = { onClickAllDownload.invoke() },
            onDismissRequest = { isShowMenu = false },
        )
    }
}
