package app.androidrik.rikkahub.ui.pages.mediacreation

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.paging.map
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.image.GeneratedImage
import app.androidrik.rikkahub.data.image.toGeneratedImage
import app.androidrik.rikkahub.data.repository.GenMediaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class GalleryImages(
    private val repository: GenMediaRepository,
    filesManager: FilesManager,
) : ViewModel() {
    val generatedImages = Pager(PagingConfig(pageSize = 20, enablePlaceholders = false)) {
        repository.getAllMedia()
    }.flow.map { page -> page.map { it.toGeneratedImage(filesManager) } }.cachedIn(viewModelScope)

    fun deleteImage(image: GeneratedImage, onFailure: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { deleteGalleryImage(image, repository::deleteMedia) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ImageGallery", "Failed to delete image", e)
                onFailure()
            }
        }
    }

    suspend fun deleteImages(images: List<GeneratedImage>) = withContext(Dispatchers.IO) {
        deleteGalleryImages(images, repository::deleteMedia)
    }
}

internal suspend fun deleteGalleryImage(image: GeneratedImage, deleteRow: suspend (Int) -> Unit) {
    deleteRow(image.id)
    val file = File(image.filePath)
    if (file.exists()) file.delete()
}

internal suspend fun deleteGalleryImages(images: List<GeneratedImage>, deleteRow: suspend (Int) -> Unit) =
    images.filter { image ->
        try {
            val file = File(image.filePath)
            check(!file.exists() || file.delete()) { "Failed to delete image file" }
            deleteRow(image.id)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            true
        }
    }
