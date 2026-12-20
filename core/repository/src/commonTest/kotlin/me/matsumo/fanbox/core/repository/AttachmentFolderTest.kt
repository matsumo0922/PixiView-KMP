package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CancellationException
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 選択先へのアクセスと保存、計測に公開する状態の境界を検証する。 */
class AttachmentFolderTest {
    private val post = RequestType.WholePost(
        post = null,
        isIgnoreFiles = false,
    )

    @Test
    fun routesByContentAndSelection() {
        for (request in listOf(RequestType.Image, RequestType.File, post)) {
            verifyTarget(request, false)
            verifyTarget(request, true)
        }
    }

    private fun verifyTarget(request: RequestType, hasSelection: Boolean) {
        val fileTarget = when {
            request == RequestType.Image -> AttachmentTarget.Photos
            hasSelection -> AttachmentTarget.Selected
            else -> AttachmentTarget.Default
        }

        assertEquals(
            expected = AttachmentTarget.Photos,
            actual = attachmentTarget(
                type = Type.Image,
                request = request,
                hasSelection = hasSelection,
            ),
        )
        assertEquals(
            expected = fileTarget,
            actual = attachmentTarget(
                type = Type.File,
                request = request,
                hasSelection = hasSelection,
            ),
        )
    }

    @Test
    fun reportsOnlyChangesBetweenDefaultAndSelected() {
        assertEquals(
            expected = "default" to "selected",
            actual = folderChange(
                wasSelected = false,
                isSelected = true,
            ),
        )
        assertEquals(
            expected = "selected" to "default",
            actual = folderChange(
                wasSelected = true,
                isSelected = false,
            ),
        )
        assertNull(
            actual = folderChange(
                wasSelected = true,
                isSelected = true,
            ),
        )
    }

    @Test
    fun onlyConfirmedMissingRootBeforeWriteInvalidatesSelection() {
        assertTrue(
            actual = needsReselection(FolderError.MissingRoot, false),
        )

        for (reason in FolderError.entries) {
            assertFalse(
                actual = needsReselection(reason, true),
            )
            if (reason != FolderError.MissingRoot) {
                assertFalse(
                    actual = needsReselection(reason, false),
                )
            }
        }
    }

    @Test
    fun collisionDoesNotPromptAnotherDownload() {
        assertFalse(
            actual = shouldNotifyFailure(FolderError.Collision),
        )
        assertTrue(
            actual = shouldNotifyFailure(FolderError.Write),
        )
    }

    @Test
    fun refreshesStaleBookmarkBeforeWrite() {
        val folder = Provider()
        val store = mutableListOf<String>()

        folder.writeAttachment(
            refresh = { store.add(it) },
            write = {
                assertEquals(
                    expected = "new",
                    actual = store.single(),
                )
            },
        )

        assertEquals(1, folder.starts)
        assertEquals(1, folder.stops)
    }

    @Test
    fun deniedAccessDoesNotStopOrWrite() {
        val folder = Provider(isGranted = false)

        val result = folderResult { folder.withAccess { error("unexpected") } }

        assertEquals(
            expected = "Access",
            actual = result.exceptionOrNull()?.message,
        )
        assertEquals(0, folder.stops)
    }

    @Test
    fun cancellationReleasesScopeAndPropagates() {
        val folder = Provider()

        assertFailsWith<CancellationException> {
            folderResult { folder.withAccess { throw CancellationException() } }
        }

        assertEquals(1, folder.stops)
    }

    @Test
    fun providerErrorDoesNotExposePath() {
        val folder = Provider()

        val result = folderResult { folder.withAccess { error("collision /private/person/photo") } }

        assertEquals(
            expected = "Storage",
            actual = result.exceptionOrNull()?.message,
        )
        assertNull(
            actual = result.exceptionOrNull()?.cause,
        )
        assertEquals(1, folder.stops)
    }

    /** start に成功した回数と stop の対応を確認する。 */
    private class Provider(
        private val isGranted: Boolean = true,
    ) : FolderAccess {
        override val isStale = true
        var starts = 0
        var stops = 0

        override fun start(): Boolean {
            starts++

            return isGranted
        }

        override fun stop() {
            stops++
        }

        override fun bookmark() = "new"
    }
}
