package com.manikant.valo.feature.settings.impl.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.model.ReceiptPhoto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface ReceiptPhotosUiState {
    data object Loading : ReceiptPhotosUiState

    /** The kept photos' details, newest first; empty when none are kept. */
    data class Shown(val photos: List<ReceiptPhoto>) : ReceiptPhotosUiState
}

/** Receipt photos (#304): the list of kept photos, which updates as one is kept or deleted. */
internal class ReceiptPhotosViewModel(photos: ReceiptPhotos) : ViewModel() {
    val state: StateFlow<ReceiptPhotosUiState> = photos.photos
        .map<List<ReceiptPhoto>, ReceiptPhotosUiState> { ReceiptPhotosUiState.Shown(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), ReceiptPhotosUiState.Loading)

    private companion object {
        const val STOP_AFTER_MILLIS = 5_000L
    }
}

internal sealed interface ReceiptPhotoImage {
    data object Loading : ReceiptPhotoImage

    /** The kept, compressed image. */
    class Shown(val bytes: ByteArray) : ReceiptPhotoImage

    /** No photo under that id (deleted, or the backup restored without it). */
    data object Missing : ReceiptPhotoImage
}

internal data class ReceiptPhotoUiState(
    val image: ReceiptPhotoImage = ReceiptPhotoImage.Loading,
    /** Delete was tapped: confirm before the photo goes. */
    val confirmDelete: Boolean = false,
    val deleted: Boolean = false,
)

/** One kept receipt photo (#304), full size; Delete asks first, and only the photo goes. */
internal class ReceiptPhotoViewModel(private val id: String, private val photos: ReceiptPhotos) : ViewModel() {

    private val mutableState = MutableStateFlow(ReceiptPhotoUiState())
    val state: StateFlow<ReceiptPhotoUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val bytes = photos.image(id)
            mutableState.update {
                it.copy(image = bytes?.let(ReceiptPhotoImage::Shown) ?: ReceiptPhotoImage.Missing)
            }
        }
    }

    fun onDelete() = mutableState.update { it.copy(confirmDelete = true) }

    fun onCancelDelete() = mutableState.update { it.copy(confirmDelete = false) }

    fun onConfirmDelete() {
        mutableState.update { it.copy(confirmDelete = false) }
        viewModelScope.launch {
            photos.delete(id)
            mutableState.update { it.copy(deleted = true) }
        }
    }
}
