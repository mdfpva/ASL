package com.mdfpva.asl.presentation.filebrowser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.asl.core.rootfs.RootfsEntryType
import com.mdfpva.asl.core.rootfs.RootfsFileBrowser
import com.mdfpva.asl.core.rootfs.RootfsFileEntry
import com.mdfpva.asl.data.repository.ExplorerFileOperations
import com.mdfpva.asl.data.repository.ExplorerFileRef
import com.mdfpva.asl.data.repository.ExplorerStorage
import com.mdfpva.asl.domain.model.Distro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class FileBrowserUiState(
    val path: String = "",
    val entries: List<RootfsFileEntry> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val previewPath: String? = null,
    val previewText: String? = null,
    val previewError: String? = null,
    val operationError: String? = null,
)

class FileBrowserViewModel(
    rootfsDir: File,
    private val distroId: String,
    private val fileOperations: ExplorerFileOperations,
) : ViewModel() {
    private val browser = RootfsFileBrowser(rootfsDir)
    private val _uiState = MutableStateFlow(FileBrowserUiState())
    val uiState: StateFlow<FileBrowserUiState> = _uiState.asStateFlow()

    init {
        navigateTo("")
    }

    fun navigateTo(path: String) {
        _uiState.update {
            it.copy(
                path = path,
                isLoading = true,
                error = null,
                previewPath = null,
                previewText = null,
                operationError = null,
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { browser.listDirectory(path) }
            _uiState.update { state ->
                if (state.path != path) return@update state
                result.fold(
                    onSuccess = { entries ->
                        state.copy(entries = entries, isLoading = false, error = null)
                    },
                    onFailure = { error ->
                        state.copy(
                            entries = emptyList(),
                            isLoading = false,
                            error = error.message ?: "Could not read this directory.",
                        )
                    },
                )
            }
        }
    }

    fun openEntry(entry: RootfsFileEntry) {
        when (entry.type) {
            RootfsEntryType.DIRECTORY -> navigateTo(entry.relativePath)
            RootfsEntryType.FILE -> openTextPreview(entry.relativePath)
            RootfsEntryType.SYMBOLIC_LINK,
            RootfsEntryType.OTHER,
            -> Unit
        }
    }

    fun openTextPreview(path: String) {
        _uiState.update {
            it.copy(previewPath = path, previewText = null, previewError = null)
        }
        loadPreview(path)
    }

    /**
     * External editors update the shared file while this ViewModel remains alive.
     * Reload the preview when ASL resumes without closing it or clearing old text.
     */
    fun refreshPreview() {
        _uiState.value.previewPath?.let(::loadPreview)
    }

    private fun loadPreview(path: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { browser.readText(path) }
            _uiState.update { state ->
                if (state.previewPath != path) return@update state
                result.fold(
                    onSuccess = { text -> state.copy(previewText = text, previewError = null) },
                    onFailure = { error ->
                        state.copy(previewError = error.message ?: "Could not preview this file.")
                    },
                )
            }
        }
    }

    fun closePreview() {
        _uiState.update { it.copy(previewPath = null, previewText = null, previewError = null) }
    }

    fun createDirectory(name: String) {
        val currentPath = _uiState.value.path
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { browser.createDirectory(currentPath, name) }
            if (result.isSuccess) {
                navigateTo(currentPath)
            } else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not create folder.")
                }
            }
        }
    }

    fun rename(entry: RootfsFileEntry, newName: String) {
        val currentPath = _uiState.value.path
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { browser.rename(entry.relativePath, newName) }
            if (result.isSuccess) {
                navigateTo(currentPath)
            } else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not rename item.")
                }
            }
        }
    }

    fun delete(entry: RootfsFileEntry) {
        val currentPath = _uiState.value.path
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { browser.delete(entry.relativePath) }
            if (result.isSuccess) {
                navigateTo(currentPath)
            } else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not delete item.")
                }
            }
        }
    }

    fun clearOperationError() {
        _uiState.update { it.copy(operationError = null) }
    }

    fun copy(entry: RootfsFileEntry) = queueTransfer(entry, cut = false)

    fun cut(entry: RootfsFileEntry) = queueTransfer(entry, cut = true)

    fun paste() {
        val currentPath = _uiState.value.path
        val destination = distroRef(currentPath)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { fileOperations.pasteInto(destination) }
            if (result.isSuccess) navigateTo(currentPath) else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not paste items.")
                }
            }
        }
    }

    private fun queueTransfer(entry: RootfsFileEntry, cut: Boolean) {
        val source = distroRef(entry.relativePath)
        if (cut) fileOperations.cut(source, entry.name) else fileOperations.copy(source, entry.name)
    }

    private fun distroRef(path: String) = ExplorerFileRef(
        storage = ExplorerStorage.DISTRO,
        distroId = distroId,
        relativePath = path,
    )

    fun navigateUp() {
        val path = _uiState.value.path
        if (path.isEmpty()) return
        navigateTo(path.substringBeforeLast('/', missingDelimiterValue = ""))
    }

    companion object {
        fun factory(
            rootfsDir: File,
            distroId: String,
            fileOperations: ExplorerFileOperations,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { FileBrowserViewModel(rootfsDir, distroId, fileOperations) }
            }
    }
}
