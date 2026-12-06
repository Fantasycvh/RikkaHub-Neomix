package app.androidrik.rikkahub

import app.androidrik.rikkahub.data.image.GeneratedImage
import app.androidrik.rikkahub.ui.pages.mediacreation.deleteGalleryImage
import app.androidrik.rikkahub.ui.pages.mediacreation.deleteGalleryImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Round 4 §7.1 Stage 0: preserve the legacy gallery's different single/batch ordering. */
class GalleryImagesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun image(id: Int, file: File) = GeneratedImage(id, "", file.absolutePath, 0L, "")

    @Test fun singleRemovesDatabaseRowBeforeFile() = runBlocking {
        val file = folder.newFile()
        val ids = mutableListOf<Int>()
        deleteGalleryImage(image(7, file)) { ids += it; assertTrue(file.exists()) }
        assertEquals(listOf(7), ids)
        assertFalse(file.exists())
    }

    @Test fun batchRemovesFilesFirstAndReturnsOnlyFailuresInOrder() = runBlocking {
        val blocked = folder.newFolder().also { File(it, "child").createNewFile() }
        val missing = File(folder.root, "missing")
        val file = folder.newFile()
        val images = listOf(image(1, blocked), image(2, missing), image(3, file))
        val ids = mutableListOf<Int>()
        val failures = deleteGalleryImages(images) { id ->
            ids += id
            if (id == 3) { assertFalse(file.exists()); error("row delete failed") }
        }
        assertEquals(listOf(2, 3), ids)
        assertEquals(listOf(images[0], images[2]), failures)
    }

    @Test(expected = CancellationException::class)
    fun batchPropagatesCancellation() = runBlocking {
        deleteGalleryImages(listOf(image(1, folder.newFile()))) { throw CancellationException() }
        Unit
    }
}
