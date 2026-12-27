package com.mdfpva.asl.presentation.filebrowser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.asl.data.repository.PhoneStorageEntry
import com.mdfpva.asl.data.repository.PhoneStorageRepository
import com.mdfpva.asl.data.repository.PhoneStorageRoot
import com.mdfpva.asl.data.repository.ExplorerFileOperations
import com.mdfpva.asl.data.repository.ExplorerFileRef
import com.mdfpva.asl.data.repository.ExplorerStorage
import com.mdfpva.asl.data.repository.DistroFolderMountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhoneStorageDirectory(
    val uri: String,
    val name: String,
)

data class PhoneStorageUiState(
    val rootName: String,
    val path: List<PhoneStorageDirectory>,
    val entries: List<PhoneStorageEntry> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val previewUri: String? = null,
    val previewName: String? = null,
    val previewText: String? = null,
    val previewError: String? = null,
    val operationError: String? = null,
)

class PhoneStorageViewModel(
    private val repository: PhoneStorageRepository,
    root: PhoneStorageRoot,
    private val fileOperations: ExplorerFileOperations,
    private val mountRepository: DistroFolderMountRepository,
) : ViewModel() {
    private val rootDirectory = PhoneStorageDirectory(root.uri, root.name)
    private val _uiState = MutableStateFlow(
        PhoneStorageUiState(rootName = root.name, path = listOf(rootDirectory)),
    )
    val uiState: StateFlow<PhoneStorageUiState> = _uiState.asStateFlow()

    init {
        load(rootDirectory.uri)
    }

    fun openEntry(entry: PhoneStorageEntry) {
        when {
            entry.isDirectory -> {
                _uiState.update { state ->
                    state.copy(
                        path = state.path + PhoneStorageDirectory(entry.uri, entry.name),
                        isLoading = true,
                        error = null,
                    )
                }
                load(entry.uri)
            }
            entry.isFile -> openPreview(entry)
        }
    }

    fun navigateUp() {
        val current = _uiState.value
        if (current.path.size <= 1) return
        val newPath = current.path.dropLast(1)
        _uiState.update { it.copy(path = newPath, isLoading = true, error = null) }
        load(newPath.last().uri)
    }

    fun closePreview() {
        _uiState.update {
            it.copy(previewUri = null, previewName = null, previewText = null, previewError = null)
        }
    }

    fun refreshPreview() {
        val current = _uiState.value
        val uri = current.previewUri ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repository.readText(uri) }
            _uiState.update { state ->
                if (state.previewUri != uri) return@update state
                result.fold(
                    onSuccess = { text -> state.copy(previewText = text, previewError = null) },
                    onFailure = { error ->
                        state.copy(previewError = error.message ?: "Could not preview this file.")
                    },
                )
            }
        }
    }

    fun createDirectory(name: String) {
        val parentUri = _uiState.value.path.lastOrNull()?.uri ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repository.createDirectory(parentUri, name) }
            if (result.isSuccess) {
                load(parentUri)
            } else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not create folder.")
                }
            }
        }
    }

    fun rename(entry: PhoneStorageEntry, newName: String) {
        val parentUri = _uiState.value.path.lastOrNull()?.uri ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repository.rename(entry.uri, newName) }
            if (result.isSuccess) {
                load(parentUri)
            } else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not rename item.")
                }
            }
        }
    }

    fun delete(entry: PhoneStorageEntry) {
        val parentUri = _uiState.value.path.lastOrNull()?.uri ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repository.delete(entry.uri) }
            if (result.isSuccess) {
                load(parentUri)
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

    fun copy(entry: PhoneStorageEntry) = queueTransfer(entry, cut = false)

    fun cut(entry: PhoneStorageEntry) = queueTransfer(entry, cut = true)

    fun paste() {
        val parentUri = _uiState.value.path.lastOrNull()?.uri ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                fileOperations.pasteInto(
                    ExplorerFileRef(storage = ExplorerStorage.ANDROID, uri = parentUri),
                )
            }
            if (result.isSuccess) load(parentUri) else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not paste items.")
                }
            }
        }
    }

    fun linkFolder(entry: PhoneStorageEntry, distroId: String, guestPath: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                mountRepository.add(distroId, entry.uri, guestPath)
            }
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(operationError = "Folder linked. Restart that distro’s terminal to apply the mount.")
                }
            } else {
                _uiState.update {
                    it.copy(operationError = result.exceptionOrNull()?.message ?: "Could not link folder.")
                }
            }
        }
    }

    private fun queueTransfer(entry: PhoneStorageEntry, cut: Boolean) {
        val source = ExplorerFileRef(storage = ExplorerStorage.ANDROID, uri = entry.uri)
        if (cut) fileOperations.cut(source, entry.name) else fileOperations.copy(source, entry.name)
    }

    private fun load(uri: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repository.list(uri) }
            _uiState.update { state ->
                if (state.path.lastOrNull()?.uri != uri || state.previewUri != null) return@update state
                result.fold(
                    onSuccess = { entries ->
                        state.copy(
                            entries = entries,
                            isLoading = false,
                            error = null,
                            operationError = null,
                        )
                    },
                    onFailure = { error ->
                        state.copy(
                            entries = emptyList(),
                            isLoading = false,
                            error = error.message ?: "Could not read this folder.",
                        )
                    },
                )
            }
        }
    }

    private fun openPreview(entry: PhoneStorageEntry) {
        _uiState.update {
            it.copy(
                previewUri = entry.uri,
                previewName = entry.name,
                previewText = null,
                previewError = null,
            )
        }
        refreshPreview()
    }

    companion object {
        fun factory(
            repository: PhoneStorageRepository,
            root: PhoneStorageRoot,
            fileOperations: ExplorerFileOperations,
            mountRepository: DistroFolderMountRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { PhoneStorageViewModel(repository, root, fileOperations, mountRepository) }
        }
    }
}
