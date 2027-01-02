package com.mdfpva.asl.presentation.distrostore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.asl.data.repository.DistroStorageAccessRepository
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.domain.model.InstallState
import com.mdfpva.asl.domain.model.asDistro
import com.mdfpva.asl.domain.model.isReady
import com.mdfpva.asl.domain.repository.DistroRepository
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

/** State of one named Linux installation in the Distro Store screen. */
data class DistroItem(
    val distro: Distro,
    val installState: InstallState,
) {
    val isInstalled: Boolean get() = installState.isReady
}

data class DistroStoreUiState(
    val definitions: List<Distro> = DistroCatalog.all,
    val items: List<DistroItem> = emptyList(),
    val error: String? = null,
    val isLoading: Boolean = true,
    val sharedStorageSupported: Boolean = false,
    val sharedStoragePermissionGranted: Boolean = false,
    val sharedStorageEnabledIds: Set<String> = emptySet(),
)

class DistroStoreViewModel(
    private val repository: DistroRepository,
    distros: List<Distro> = DistroCatalog.all,
    private val storageAccess: DistroStorageAccessRepository? = null,
    private val beforeDeleteInstance: suspend (String) -> Unit = {},
    private val onInstanceDeleted: (String) -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(DistroStoreUiState(definitions = distros))
    val uiState: StateFlow<DistroStoreUiState> = _uiState.asStateFlow()

    private val _events = Channel<StoreEvent>(Channel.BUFFERED)
    val events: Flow<StoreEvent> = _events.receiveAsFlow()

    private val installJobs = mutableMapOf<String, Job>()
    private val uninstallJobs = mutableMapOf<String, Job>()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val refreshed = withContext(Dispatchers.IO) {
                val definitions = _uiState.value.definitions.associateBy { it.id }
                val items = repository.instances().mapNotNull { instance ->
                    definitions[instance.definitionId]?.let { definition ->
                        DistroItem(
                            distro = instance.asDistro(definition),
                            installState = if (instance.installed) {
                                InstallState.Ready
                            } else {
                                InstallState.NotInstalled
                            },
                        )
                    }
                }
                Triple(
                    items,
                    storageAccess?.isSharedStorageSupported() == true,
                    storageAccess?.hasSystemSharedStoragePermission() == true,
                )
            }
            val enabledIds = refreshed.first.asSequence()
                .map { it.distro.id }
                .filter { storageAccess?.isSharedStorageEnabled(it) == true }
                .toSet()
            _uiState.update {
                it.copy(
                    items = refreshed.first,
                    error = null,
                    isLoading = false,
                    sharedStorageSupported = refreshed.second,
                    sharedStoragePermissionGranted = refreshed.third,
                    sharedStorageEnabledIds = enabledIds,
                )
            }
        }
    }

    fun onSetSharedStorageEnabled(instanceId: String, enabled: Boolean) {
        val access = storageAccess ?: return
        if (enabled && !access.hasSystemSharedStoragePermission()) {
            showError("First allow Android shared-storage access in ASL Files.")
            return
        }
        access.setSharedStorageEnabled(instanceId, enabled)
        _uiState.update { state ->
            state.copy(
                sharedStorageEnabledIds = if (enabled) {
                    state.sharedStorageEnabledIds + instanceId
                } else {
                    state.sharedStorageEnabledIds - instanceId
                },
                error = null,
            )
        }
    }

    /** Creates a separately named instance and starts installing it. */
    fun onCreateInstance(definitionId: String, name: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.createInstance(definitionId, name)
            }
            result.fold(
                onSuccess = { instance ->
                    val distro = withContext(Dispatchers.IO) {
                        repository.distroForInstance(instance.id)
                    }
                    if (distro == null) {
                        showError("Could not load the new Linux installation.")
                    } else {
                        _uiState.update {
                            it.copy(
                                items = it.items + DistroItem(distro, InstallState.NotInstalled),
                                error = null,
                            )
                        }
                        onInstallClick(instance.id)
                    }
                },
                onFailure = { error ->
                    showError(error.message ?: "Could not create the Linux installation.")
                },
            )
        }
    }

    fun onRenameInstance(instanceId: String, name: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.renameInstance(instanceId, name)
            }
            result.fold(
                onSuccess = { instance ->
                    val distro = withContext(Dispatchers.IO) {
                        repository.distroForInstance(instance.id)
                    }
                    if (distro != null) {
                        _uiState.update { state ->
                            state.copy(
                                items = state.items.map { item ->
                                    if (item.distro.id == instanceId) item.copy(distro = distro) else item
                                },
                                error = null,
                            )
                        }
                    }
                },
                onFailure = { error ->
                    showError(error.message ?: "Could not rename the Linux installation.")
                },
            )
        }
    }

    /** Installs one instance (or opens its terminal if already installed). */
    fun onInstallClick(instanceId: String) {
        if (installJobs[instanceId]?.isActive == true) return
        if (uninstallJobs[instanceId]?.isActive == true) return
        installJobs[instanceId] = viewModelScope.launch {
            val distro = withContext(Dispatchers.IO) {
                repository.distroForInstance(instanceId)
            } ?: run {
                showError("Linux installation not found.")
                return@launch
            }
            repository.install(distro).collect { state ->
                updateItem(instanceId) { it.copy(installState = state) }
                if (state == InstallState.Ready) {
                    _events.send(StoreEvent.OpenTerminal(instanceId))
                }
            }
        }
    }

    /** Removes only this instance's rootfs and persisted metadata. */
    fun onDeleteInstance(instanceId: String) {
        if (installJobs[instanceId]?.isActive == true) return
        if (uninstallJobs[instanceId]?.isActive == true) return
        uninstallJobs[instanceId] = viewModelScope.launch {
            val distro = withContext(Dispatchers.IO) {
                repository.distroForInstance(instanceId)
            } ?: run {
                showError("Linux installation not found.")
                return@launch
            }
            try {
                beforeDeleteInstance(instanceId)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                showError(error.message ?: "Could not stop the Linux session.")
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                repository.uninstall(distro).fold(
                    onSuccess = { repository.deleteInstance(instanceId) },
                    onFailure = { Result.failure(it) },
                )
            }
            result.fold(
                onSuccess = {
                    onInstanceDeleted(instanceId)
                    _uiState.update { state ->
                        state.copy(items = state.items.filterNot { it.distro.id == instanceId })
                    }
                },
                onFailure = { error ->
                    updateItem(instanceId) {
                        it.copy(
                            installState = InstallState.Error(
                                error.message ?: "Could not delete the Linux installation.",
                                existingFiles = true,
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun showError(message: String) {
        _uiState.update { it.copy(error = message) }
    }

    private fun updateItem(instanceId: String, transform: (DistroItem) -> DistroItem) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.distro.id == instanceId) transform(item) else item
                },
            )
        }
    }

    sealed interface StoreEvent {
        data class OpenTerminal(val distroId: String) : StoreEvent
    }

    companion object {
        fun factory(
            repository: DistroRepository,
            storageAccess: DistroStorageAccessRepository? = null,
            beforeDeleteInstance: suspend (String) -> Unit = {},
            onInstanceDeleted: (String) -> Unit = {},
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DistroStoreViewModel(
                    repository = repository,
                    storageAccess = storageAccess,
                    beforeDeleteInstance = beforeDeleteInstance,
                    onInstanceDeleted = onInstanceDeleted,
                )
            }
        }
    }
}
