package com.mdfpva.asl.presentation.terminal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.asl.AppContainer
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.core.network.PortForwardRule
import com.mdfpva.asl.core.network.TcpPortForwarder
import com.mdfpva.asl.core.terminal.TerminalEmulator
import com.mdfpva.asl.core.terminal.TerminalSession
import com.mdfpva.asl.core.terminal.TerminalSnapshot
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TerminalUiState(
    val snapshot: TerminalSnapshot = TerminalSnapshot(
        history = emptyList(),
        screen = emptyList(),
        cursorRow = 0,
        cursorCol = 0,
        cursorVisible = false,
        appCursorKeys = false,
        altScreen = false,
    ),
    val isRunning: Boolean = true,
    val exitCode: Int? = null,
    val error: String? = null,
    val portForwards: List<PortForwardRule> = emptyList(),
    val portForwardError: String? = null,
)

class TerminalViewModel(
    private val container: AppContainer,
    private val distro: Distro = DistroCatalog.alpine,
) : ViewModel() {

    private val emulator = TerminalEmulator(INITIAL_ROWS, INITIAL_COLS)
    private val portForwarder = TcpPortForwarder()
    private val _uiState = MutableStateFlow(TerminalUiState(snapshot = emulator.snapshot()))
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    private var session: TerminalSession? = null
    private var currentRows = INITIAL_ROWS
    private var currentCols = INITIAL_COLS

    init {
        viewModelScope.launch {
            portForwarder.rules.collect { rules ->
                _uiState.update { it.copy(portForwards = rules) }
            }
        }
        startSession()
    }

    private fun startSession() {
        viewModelScope.launch {
            // Apply the current setup (DNS, permissions, glibc compatibility)
            // to rootfs installed by earlier app versions as well.
            val prepareResult = withContext(Dispatchers.IO) {
                container.distroRepository.ensurePrepared(distro)
            }
            if (prepareResult.isFailure) {
                fail(prepareResult.exceptionOrNull()?.message ?: "Failed to prepare rootfs.")
                return@launch
            }

            val rootfsDir = container.distroRepository.rootfsDir(distro)
            val builder = container.prootCommandBuilder
            val argv = builder.buildInteractiveCommand(rootfsDir).toTypedArray()
            val envp = builder.buildEnvironment(builder.interactiveEnvironment(rootfsDir))
                .map { (key, value) -> "$key=$value" }
                .toTypedArray()

            val newSession = TerminalSession(
                argv = argv,
                environment = envp,
                workingDir = container.filesDir.absolutePath,
                initialRows = currentRows,
                initialCols = currentCols,
            )
            session = newSession

            val startResult = newSession.start()
            if (startResult.isFailure) {
                fail(startResult.exceptionOrNull()?.message ?: "Failed to start PRoot.")
                return@launch
            }

            newSession.events.collect { event ->
                when (event) {
                    is TerminalSession.Event.Output -> {
                        val snapshot = emulator.feed(event.text)
                        _uiState.update { it.copy(snapshot = snapshot) }
                    }

                    is TerminalSession.Event.Exited -> {
                        val snapshot = emulator.feed(
                            "\r\n[Process exited — code ${event.exitCode}]\r\n",
                        )
                        _uiState.update { state ->
                            state.copy(
                                snapshot = snapshot,
                                isRunning = false,
                                exitCode = event.exitCode,
                            )
                        }
                    }

                    is TerminalSession.Event.Error -> {
                        val message = event.message
                        val snapshot = emulator.feed("\r\n[Error] $message\r\n")
                        _uiState.update { state ->
                            state.copy(
                                snapshot = snapshot,
                                isRunning = false,
                                error = message,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun fail(message: String) {
        val snapshot = emulator.feed("\r\n[Error] $message\r\n")
        _uiState.update { state ->
            state.copy(
                snapshot = snapshot,
                isRunning = false,
                error = message,
            )
        }
    }

    /** Sends text exactly as typed (without Enter). */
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

    fun startPortForward(guestPort: Int, hostPort: Int, exposure: PortForwardExposure) {
        viewModelScope.launch {
            val result = portForwarder.start(guestPort, hostPort, exposure)
            _uiState.update {
                it.copy(portForwardError = result.exceptionOrNull()?.message)
            }
        }
    }

    fun stopPortForward(id: String) {
        viewModelScope.launch {
            portForwarder.stop(id)
            _uiState.update { it.copy(portForwardError = null) }
        }
    }

    fun clearPortForwardError() {
        _uiState.update { it.copy(portForwardError = null) }
    }

    fun resize(rows: Int, cols: Int) {
        if (rows == currentRows && cols == currentCols) return
        currentRows = rows
        currentCols = cols
        emulator.resize(rows, cols)
        _uiState.update { it.copy(snapshot = emulator.snapshot()) }
        val activeSession = session
        if (activeSession != null) {
            viewModelScope.launch(Dispatchers.IO) {
                activeSession.resize(rows, cols)
            }
        }
    }

    override fun onCleared() {
        session?.close()
        session = null
        portForwarder.close()
        super.onCleared()
    }

    companion object {
        private const val INITIAL_ROWS = 24
        private const val INITIAL_COLS = 80

        fun factory(container: AppContainer, distro: Distro): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { TerminalViewModel(container, distro) }
            }
    }
}
