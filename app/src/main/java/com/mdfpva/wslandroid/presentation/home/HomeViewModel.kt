package com.mdfpva.wslandroid.presentation.home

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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val installState: InstallState = InstallState.NotInstalled,
)

class HomeViewModel(
    private val repository: DistroRepository,
    private val distro: Distro = DistroCatalog.alpine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(installState = InstallState.NotInstalled))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    private var installJob: Job? = null

    init {
        // Verificação do marcador em disco (Dispatchers.IO, nunca na main thread).
        viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) { repository.isInstalled(distro) }
            if (installed && installJob?.isActive != true &&
                _uiState.value.installState == InstallState.NotInstalled
            ) {
                _uiState.value = HomeUiState(installState = InstallState.Ready)
            }
        }
    }

    /**
     * Botão principal: instala (se necessário) e abre o terminal quando estiver
     * pronto. Se já estiver instalado, o repositório emite Ready de imediato.
     */
    fun onStartClicked() {
        if (installJob?.isActive == true) return
        installJob = viewModelScope.launch {
            repository.install(distro).collect { state ->
                _uiState.value = HomeUiState(installState = state)
                if (state is InstallState.Ready) {
                    _events.send(HomeEvent.OpenTerminal)
                }
            }
        }
    }

    sealed interface HomeEvent {
        data object OpenTerminal : HomeEvent
    }

    companion object {
        fun factory(repository: DistroRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(repository) }
        }
    }
}
