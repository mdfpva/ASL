package com.mdfpva.asl.presentation.filebrowser

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.asl.AppContainer
import com.mdfpva.asl.data.repository.PhoneStorageRoot
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ExplorerHomeUiState(
    val installedDistros: List<Distro> = emptyList(),
    val phoneFolders: List<PhoneStorageRoot> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
)

class ExplorerHomeViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ExplorerHomeUiState())
    val uiState: StateFlow<ExplorerHomeUiState> = _uiState.asStateFlow()
    private var refreshJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val result = withContext(Dispatchers.IO) {
                val distros = DistroCatalog.all.filter(container.distroRepository::isInstalled)
                distros to container.phoneStorageRepository.grantedRoots()
            }
            _uiState.update {
                it.copy(
                    installedDistros = result.first,
                    phoneFolders = result.second,
                    isLoading = false,
                )
            }
        }
    }

    fun addPhoneFolder(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                container.phoneStorageRepository.addTree(uri)
            }
            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = result.exceptionOrNull()?.message ?: "Could not grant folder access.",
                    )
                }
            } else {
                refresh()
            }
        }
    }

    fun removePhoneFolder(uri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.phoneStorageRepository.removeTree(uri)
            val folders = container.phoneStorageRepository.grantedRoots()
            _uiState.update { it.copy(phoneFolders = folders, error = null) }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { ExplorerHomeViewModel(container) }
            }
    }
}
