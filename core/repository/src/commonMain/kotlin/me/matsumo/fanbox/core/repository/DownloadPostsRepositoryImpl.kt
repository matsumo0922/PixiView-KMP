package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import me.matsumo.fanbox.core.common.util.recordException
import me.matsumo.fanbox.core.datastore.SettingDataStore
import me.matsumo.fanbox.core.logs.category.PostsLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.DownloadFileType
import me.matsumo.fanbox.core.model.DownloadState
import me.matsumo.fanbox.core.model.FanboxDownloadItems
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostDetail.FileItem
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
import me.matsumo.fanbox.core.model.fanbox.PostId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

internal fun <T : Any> createDownloadRepository(
    storage: DownloadStorage<T>,
    userDataStore: SettingDataStore,
    fanboxRepository: FanboxRepository,
    scope: CoroutineScope,
    parallelism: Int?,
    execution: DownloadExecution,
): DownloadPostsRepository = DownloadPostsRepositoryImpl(
    storage = storage,
    getPostDetail = fanboxRepository::getPostDetail,
    download = fanboxRepository::download,
    fileType = { userDataStore.setting.first().downloadFileType },
    scope = scope,
    parallelism = parallelism,
    execution = execution,
)

/** 投稿単位で待機列を処理する。[parallelism] が null の場合は投稿内の並列数を制限しない。 */
internal class DownloadPostsRepositoryImpl<T : Any>(
    private val storage: DownloadStorage<T>,
    private val getPostDetail: suspend (PostId) -> PostDetail,
    private val download: suspend (url: String, onDownload: (Float) -> Unit, onChunk: suspend (ByteArray) -> Unit) -> Unit,
    private val fileType: suspend () -> DownloadFileType,
    scope: CoroutineScope,
    parallelism: Int?,
    private val execution: DownloadExecution,
    private val reportFailure: (Throwable) -> Unit = ::recordException,
    private val operations: DownloadOperations = DownloadOperations(),
    private val logDownload: (Item, Boolean) -> Unit = ::sendDownloadLog,
) : DownloadPostsRepository {
    private val semaphore = parallelism?.let { Semaphore(it) }
    private var lastCompletion: TimeMark? = null
    private val running = MutableStateFlow<DownloadRun?>(null)
    private val pending = MutableStateFlow(emptyList<FanboxDownloadItems>())
    private val state = MutableStateFlow<DownloadState>(DownloadState.None)

    override val reservingPosts = pending.asStateFlow()
    override val downloadState = state.asStateFlow()

    init {
        scope.launch {
            while (isActive) {
                processQueue()
            }
        }
    }

    private suspend fun processQueue() {
        pending.first { it.isNotEmpty() }

        execution.awaitForeground()

        if (pending.value.isEmpty()) {
            state.value = DownloadState.None
            return
        }

        val progress = QueueProgress(pending)
        val session = DownloadSession(execution, progress)

        session.execute {
            drain(session)
        }

        state.value = DownloadState.None
    }

    private suspend fun drain(session: DownloadSession) {
        while (session.isOpen) {
            currentCoroutineContext().ensureActive()

            awaitRequestInterval()

            val request = pending.value.firstOrNull() ?: break

            processNext(session, request)

            if (execution.requestInterval.isPositive()) lastCompletion = TimeSource.Monotonic.markNow()
        }
    }

    // 最初の要求は待たず、次の要求までの間隔はキューをまたいでも維持する。全件取消時は直ちに終了する。
    private suspend fun awaitRequestInterval() {
        val previous = lastCompletion ?: return

        if (pending.value.isEmpty()) return

        val remaining = execution.requestInterval - previous.elapsedNow()

        withTimeoutOrNull(remaining) {
            pending.first { it.isEmpty() }
        }
    }

    private suspend fun processNext(session: DownloadSession, request: FanboxDownloadItems) {
        val run = DownloadRun(request.key, session)

        running.value = run

        try {
            session.progress.start(request.key)

            val result = run.execute { claimAndProcess(request, run) }

            when (result) {
                RunResult.Retry -> requeue(request, run)
                RunResult.Interrupted -> execution.notifyInterrupted()
                RunResult.Partial -> execution.notifyPartial()
                RunResult.Completed, RunResult.Stopped -> Unit
            }

            recordOutcome(run, result)

            if (!run.isClaimed) session.progress.start(null)

            if (run.isClaimed && session.isOpen) {
                session.record(
                    isSuccessful = result == RunResult.Completed && run.progress.isSuccessful,
                )
            }

            if (result != RunResult.Completed) state.value = DownloadState.None
        } finally {
            running.value = null
        }
    }

    private fun recordOutcome(run: DownloadRun, result: RunResult) {
        if (!run.isClaimed) return
        if (result == RunResult.Retry && !run.isCancelled) return

        val outcome = run.outcome.value.copy(
            cancelled = result == RunResult.Stopped || result == RunResult.Retry,
            interrupted = result == RunResult.Interrupted || result == RunResult.Partial,
        )

        operations.finish(run.key, outcome)
    }

    private fun requeue(request: FanboxDownloadItems, run: DownloadRun) {
        // 開始直前の期限切れでは先頭に残っているため、同じキーを重複させない。
        pending.update { queue ->
            if (run.isCancelled || queue.any { it.key == request.key }) queue else listOf(request) + queue
        }

        if (run.isCancelled) cancelDownload(request.key)
    }

    private suspend fun claimAndProcess(request: FanboxDownloadItems, run: DownloadRun) {
        while (true) {
            val queue = pending.value

            if (queue.firstOrNull()?.key != request.key) return

            currentCoroutineContext().ensureActive()

            if (pending.compareAndSet(queue, queue.drop(1))) break
        }

        run.claim()

        state.value = DownloadState.Downloading(request, 0f)

        try {
            process(request, run)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Throwable) {
            run.outcome.update { it.copy(unresolved = true) }
            reportDownloadFailure(exception)
            Napier.e(exception) { "Failed to process download request" }
        }
    }

    private suspend fun process(request: FanboxDownloadItems, run: DownloadRun) {
        val items = resolveItems(request)

        if (items.isEmpty()) {
            run.progress.finishEmpty()

            return
        }

        val received = arrayOfNulls<Pair<Item, T>>(items.size)

        try {
            receiveAll(
                request = request,
                items = items,
                received = received,
            )

            for ((index, download) in received.withIndex()) {
                val (item, data) = download ?: continue

                while (storage.shouldAwaitForeground(item)) {
                    run.resumeInForeground { isWaiting ->
                        // 待機中はキューで取消ボタンを表示し、保存再開後は受信完了に戻す。
                        state.value = DownloadState.Downloading(
                            items = request,
                            progress = if (isWaiting) -1f else 1f,
                        )
                    }
                }

                currentCoroutineContext().ensureActive()

                if (!run.startSaving()) return

                // ここからは save が中断時も一時データを破棄する。
                received[index] = null
                val isSaved = saveItem(
                    item = item,
                    requestType = request.requestType,
                    data = data,
                )

                if (isSaved) run.progress.saved(items.size)
            }
        } finally {
            for ((_, data) in received.filterNotNull()) storage.discard(data)
        }
    }

    private suspend fun receiveAll(
        request: FanboxDownloadItems,
        items: List<Item>,
        received: Array<Pair<Item, T>?>,
    ): Unit = coroutineScope {
        val progress = List(items.size) { MutableStateFlow(0f) }
        val transfers = items.mapIndexed { index, item ->
            async {
                received[index] = transfer(item) { value ->
                    progress[index].value = value
                    updateProgress(request, progress)
                }
            }
        }

        transfers.awaitAll()
    }

    private suspend fun saveItem(
        item: Item,
        requestType: RequestType,
        data: T,
    ): Boolean {
        val result = attempt("Failed to save item") {
            storage.save(
                item = item,
                requestType = requestType,
                data = data,
            )
        }

        currentCoroutineContext().ensureActive()
        logResult(item, result.isSuccess)

        return result.isSuccess
    }

    private fun reportDownloadFailure(exception: Throwable) {
        attempt("Failed to report download error") { reportFailure(exception) }
    }

    private fun logResult(item: Item, success: Boolean) {
        running.value?.outcome?.update {
            if (success) it.copy(saved = it.saved + 1) else it.copy(failed = it.failed + 1)
        }

        attempt("Failed to log download") { logDownload(item, success) }
    }

    private inline fun <R> attempt(message: String, block: () -> R): Result<R> = try {
        Result.success(block())
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Throwable) {
        Napier.e(exception) { message }
        Result.failure(exception)
    }

    private suspend fun resolveItems(request: FanboxDownloadItems): List<Item> {
        val type = request.requestType
        if (type !is RequestType.WholePost) return request.items

        val body = getPostDetail(request.postId).body
        val images = body.imageItems.mapIndexed(::imageItem)

        return if (type.isIgnoreFiles) images else images + body.fileItems.map(::fileItem)
    }

    private fun updateProgress(request: FanboxDownloadItems, progress: List<MutableStateFlow<Float>>) {
        val fraction = progress.sumOf { it.value.toDouble() }.toFloat() / progress.size

        running.value?.progress?.receiving(fraction)
        state.value = DownloadState.Downloading(request, fraction)
    }

    private suspend fun transfer(item: Item, onProgress: (Float) -> Unit): Pair<Item, T>? {
        val limit = semaphore ?: return downloadItem(item, onProgress)

        return limit.withPermit { downloadItem(item, onProgress) }
    }

    private suspend fun downloadItem(item: Item, onProgress: (Float) -> Unit): Pair<Item, T>? {
        val result = attempt("Failed to download item") {
            val url = item.downloadUrl(
                fileType = fileType(),
            )
            val data = storage.receive(item) { write -> download(url, onProgress, write) }

            data.also { onProgress(1f) }
        }

        result.onFailure { exception ->
            currentCoroutineContext().ensureActive()
            reportDownloadFailure(exception)
            logResult(item, false)
        }

        return result.getOrNull()?.let { item to it }
    }

    override fun cancelDownload(key: String) {
        running.value?.takeIf { it.key == key }?.cancelRetry()
        val previous = pending.getAndUpdate { posts -> posts.filter { it.key != key } }

        if (previous.any { it.key == key }) operations.finish(key, DownloadOutcome(cancelled = true))
    }

    override fun requestDownloadPost(post: Post, isIgnoreFiles: Boolean) {
        requestDownloadPosts(listOf(post), isIgnoreFiles)
    }

    override fun requestDownloadPosts(posts: List<Post>, isIgnoreFiles: Boolean) {
        val requests = posts.map { post ->
            FanboxDownloadItems(
                postId = post.id,
                title = post.title,
                items = emptyList(),
                requestType = RequestType.WholePost(post, isIgnoreFiles),
                key = Uuid.random().toHexString(),
            )
        }

        operations.accept(
            keys = requests.map { it.key },
            source = "creator_bulk",
            type = "whole_post",
        )
        pending.update { it + requests }
    }

    override fun requestDownloadImages(
        postId: PostId,
        title: String,
        images: List<ImageItem>,
        fromViewer: Boolean,
    ) {
        enqueue(
            postId = postId,
            title = title,
            items = images.mapIndexed(::imageItem),
            type = RequestType.Image,
            source = if (fromViewer) "image_viewer" else "post_detail",
        )
    }

    override fun requestDownloadFiles(
        postId: PostId,
        title: String,
        files: List<FileItem>,
    ) {
        enqueue(
            postId = postId,
            title = title,
            items = files.map(::fileItem),
            type = RequestType.File,
            source = "post_detail",
        )
    }

    private fun enqueue(
        postId: PostId,
        title: String,
        items: List<Item>,
        type: RequestType,
        source: String,
    ) {
        val request = FanboxDownloadItems(
            postId = postId,
            title = title,
            items = items,
            requestType = type,
            key = Uuid.random().toHexString(),
        )

        operations.accept(
            keys = listOf(request.key),
            source = source,
            type = if (type == RequestType.Image) "image" else "file",
        )
        pending.update { it + request }
    }

    override suspend fun getSaveDirectory(requestType: RequestType): String = storage.getSaveDirectory(requestType)
}

private fun imageItem(index: Int, image: ImageItem): Item {
    val number = index.toString().padStart(
        length = 3,
        padChar = '0',
    )

    return Item(
        postId = image.postId,
        itemId = image.id,
        name = "image-$number-${image.postId.value}-${image.id.value}",
        extension = image.extension,
        originalUrl = image.originalUrl,
        thumbnailUrl = image.thumbnailUrl,
        type = Type.Image,
    )
}

private fun fileItem(file: FileItem): Item = Item(
    postId = file.postId,
    itemId = file.id,
    name = "file-${file.postId.value}-${file.id.value}",
    extension = file.extension,
    originalUrl = file.url,
    thumbnailUrl = "",
    type = Type.File,
)

private fun Item.downloadUrl(fileType: DownloadFileType): String = if (extension.lowercase() != "gif" || fileType == DownloadFileType.ORIGINAL) originalUrl else thumbnailUrl

private fun sendDownloadLog(item: Item, success: Boolean) {
    PostsLog.download(
        type = item.type.name.lowercase(),
        postId = item.postId.value,
        extension = item.extension,
        isSuccess = success,
    ).send()
}
