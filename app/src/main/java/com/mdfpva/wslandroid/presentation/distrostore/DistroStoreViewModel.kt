package com.mdfpva.wslandroid.presentation.distrostore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.wslandroid.domain.model.Distro
import com.mdfpva.wslandroid.domain.model.DistroCatalog
import com.mdfpva.wslandroid.domain.model.InstallState
import com.mdfpva.wslandroid.domain.repository.DistroRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Estado de uma distro no ecrã Distro Store. */
data class DistroItem(
    val distro: Distro,
    val installState: InstallState,
) {
    val isInstalled: Boolean get() = installState is InstallState.Ready
}

data class DistroStoreUiState(
    val items: List<DistroItem> = emptyList(),
)

class DistroStoreViewModel(
    private val repository: DistroRepository,
    distros: List<Distro> = DistroCatalog.all,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DistroStoreUiState(distros.map { DistroItem(it, InstallState.NotInstalled) }),
    )
    val uiState: StateFlow<DistroStoreUiState> = _uiState.asStateFlow()

    private val _events = Channel<StoreEvent>(Channel.BUFFERED)
    val events: Flow<StoreEvent> = _events.receiveAsFlow()

    private val installJobs = mutableMapOf<String, Job>()
    private val uninstallJobs = mutableMapOf<String, Job>()

    init {
        // Verifica que distros já estão instaladas (I/O fora da main thread).
        viewModelScope.launch {
            val readyIds = withContext(Dispatchers.IO) {
                repository.installedIds()
                    .mapNotNull { DistroCatalog.byId(it) }
                    .filter { repository.isInstalled(it) }
                    .map { it.id }
                    .toSet()
            }
            if (readyIds.isEmpty()) return@launch
            _uiState.update { state ->
                state.copy(
                    items = state.items.map { item ->
                        if (item.distro.id in readyIds && item.installState == InstallState.NotInstalled) {
                            item.copy(installState = InstallState.Ready)
                        } else {
                            item
                        }
                    },
                )
            }
        }
    }

    /** Instala a distro (ou reemite Ready se já estiver instalada). */
    fun onInstallClick(distroId: String) {
        val distro = findDistro(distroId) ?: return
        if (installJobs[distroId]?.isActive == true) return
        if (uninstallJobs[distroId]?.isActive == true) return
        installJobs[distroId] = viewModelScope.launch {
            repository.install(distro).collect { state ->
                updateItem(distroId) { it.copy(installState = state) }
                if (state is InstallState.Ready) {
                    _events.send(StoreEvent.OpenTerminal(distroId))
                }
            }
        }
    }

    /** Remove o rootfs e os metadados da distro. */
    fun onUninstallClick(distroId: String) {
        val distro = findDistro(distroId) ?: return
        if (installJobs[distroId]?.isActive == true) return
        if (uninstallJobs[distroId]?.isActive == true) return
        uninstallJobs[distroId] = viewModelScope.launch {
            repository.uninstall(distro).fold(
                onSuccess = {
                    updateItem(distroId) { it.copy(installState = InstallState.NotInstalled) }
                },
                onFailure = { error ->
                    updateItem(distroId) {
                        it.copy(
                            installState = InstallState.Error(
                                error.message ?: "Could not delete the distro.",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun findDistro(distroId: String): Distro? =
        _uiState.value.items.firstOrNull { it.distro.id == distroId }?.distro

    private fun updateItem(distroId: String, transform: (DistroItem) -> DistroItem) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.distro.id == distroId) transform(item) else item
                },
            )
        }
    }

    sealed interface StoreEvent {
        data class OpenTerminal(val distroId: String) : StoreEvent
    }

    companion object {
        fun factory(repository: DistroRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { DistroStoreViewModel(repository) }
        }
    }
}
