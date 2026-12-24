package com.mdfpva.wslandroid.presentation.terminal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.wslandroid.AppContainer
import com.mdfpva.wslandroid.core.terminal.TerminalSession
import com.mdfpva.wslandroid.core.terminal.TerminalTextBuffer
import com.mdfpva.wslandroid.domain.model.Distro
import com.mdfpva.wslandroid.domain.model.DistroCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TerminalUiState(
    val text: String = "",
    val isRunning: Boolean = true,
    val exitCode: Int? = null,
    val error: String? = null,
)

class TerminalViewModel(
    private val container: AppContainer,
    private val distro: Distro = DistroCatalog.alpine,
) : ViewModel() {

    private val textBuffer = TerminalTextBuffer()
    private val _uiState = MutableStateFlow(TerminalUiState())
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    private var session: TerminalSession? = null

    init {
        startSession()
    }

    private fun startSession() {
        val rootfsDir = container.distroRepository.rootfsDir(distro)
        val builder = container.prootCommandBuilder
        val argv = builder.buildInteractiveCommand(rootfsDir).toTypedArray()
        val envp = builder.buildEnvironment()
            .map { (key, value) -> "$key=$value" }
            .toTypedArray()

        val newSession = TerminalSession(
            argv = argv,
            environment = envp,
            workingDir = container.filesDir.absolutePath,
        )
        session = newSession

        val startResult = newSession.start()
        if (startResult.isFailure) {
            val message = startResult.exceptionOrNull()?.message ?: "Falha ao iniciar o PRoot."
            _uiState.value = TerminalUiState(isRunning = false, error = message)
            return
        }

        viewModelScope.launch {
            newSession.events.collect { event ->
                when (event) {
                    is TerminalSession.Event.Output -> {
                        val snapshot = textBuffer.append(event.text)
                        _uiState.update { it.copy(text = snapshot) }
                    }

                    is TerminalSession.Event.Exited -> {
                        _uiState.update { state ->
                            state.copy(isRunning = false, exitCode = event.exitCode)
                        }
                    }

                    is TerminalSession.Event.Error -> {
                        _uiState.update { state ->
                            state.copy(isRunning = false, error = event.message)
                        }
                    }
                }
            }
        }
    }

    /** Envia texto tal como foi escrito (sem Enter). */
    fun sendInput(text: String) {
        session?.write(text)
    }

    fun sendCtrlC() {
        session?.write("\u0003")
    }

    fun sendTab() {
        session?.write("\t")
    }

    fun sendEscape() {
        session?.write("\u001b")
    }

    fun resize(rows: Int, cols: Int) {
        session?.resize(rows, cols)
    }

    override fun onCleared() {
        session?.close()
        session = null
        super.onCleared()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { TerminalViewModel(container) }
        }
    }
}
