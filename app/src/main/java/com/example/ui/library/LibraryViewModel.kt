package com.example.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PreferencesRepository
import com.example.data.repository.PhotoRepository
import com.example.domain.model.PhotoAsset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val isImporting: Boolean = false,
    val importError: String? = null,
    val lastImportedId: String? = null
)

class LibraryViewModel(
    private val photoRepository: PhotoRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    val photos: StateFlow<List<PhotoAsset>> = photoRepository.allPhotos.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val languageCode: StateFlow<String> = preferencesRepository.languageFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = "en"
    )

    val isDarkTheme: StateFlow<Boolean> = preferencesRepository.isDarkThemeFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    fun importPhoto(uri: Uri, onImported: ((String) -> Unit)? = null) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isImporting = true, importError = null)
            val result = photoRepository.importFromUri(uri)
            result.onSuccess { asset ->
                _uiState.value = _uiState.value.copy(
                    isImporting = false,
                    lastImportedId = asset.id
                )
                onImported?.invoke(asset.id)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isImporting = false,
                    importError = err.message ?: "Import failed"
                )
            }
        }
    }

    fun importMultiple(uris: List<Uri>, onLastImported: ((String) -> Unit)? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isImporting = true, importError = null)
            var lastId: String? = null
            var errorMsg: String? = null
            for (uri in uris) {
                photoRepository.importFromUri(uri)
                    .onSuccess { lastId = it.id }
                    .onFailure { errorMsg = it.message }
            }
            _uiState.value = _uiState.value.copy(
                isImporting = false,
                importError = if (lastId == null) errorMsg else null,
                lastImportedId = lastId
            )
            if (uris.size == 1 && lastId != null) {
                onLastImported?.invoke(lastId!!)
            }
        }
    }

    fun deletePhoto(photoId: String) {
        viewModelScope.launch {
            photoRepository.deletePhoto(photoId)
        }
    }

    fun setLanguage(code: String) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(code)
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            preferencesRepository.setDarkTheme(!isDarkTheme.value)
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(importError = null)
    }

    class Factory(
        private val photoRepository: PhotoRepository,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(photoRepository, preferencesRepository) as T
        }
    }
}
