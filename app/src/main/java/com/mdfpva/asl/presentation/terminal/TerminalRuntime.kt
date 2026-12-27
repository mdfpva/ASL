package com.mdfpva.asl.presentation.terminal

import com.mdfpva.asl.AppContainer
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.core.network.PortForwardRule
import com.mdfpva.asl.core.network.TcpPortForwarder
import com.mdfpva.asl.core.terminal.TerminalEmulator
import com.mdfpva.asl.core.terminal.TerminalSession
import com.mdfpva.asl.core.terminal.TerminalSnapshot
import com.mdfpva.asl.domain.model.Distro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns one terminal process and its port forwards for the lifetime of the
 * bound/started [TerminalBackgroundService], rather than the UI ViewModel.
 */
class TerminalRuntime(
    private val container: AppContainer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var emulator = TerminalEmulator(INITIAL_ROWS, INITIAL_COLS)
    private var session: TerminalSession? = null
    private var portForwarder = TcpPortForwarder()
    private var currentRows = INITIAL_ROWS
    private var currentCols = INITIAL_COLS
    private var sessionDistroId: String? = null
    private var startJobActive = false
    private var closed = false

    private val _uiState = MutableStateFlow(
        TerminalUiState(snapshot = emulator.snapshot()),
    )
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            portForwarder.rules.collect { rules ->
                _uiState.update { it.copy(portForwards = rules) }
            }
        }
    }

    fun start(distro: Distro) {
        if (closed || startJobActive || session != null) return
        startJobActive = true
        sessionDistroId = distro.id
        scope.launch {
            try {
                val prepareResult = withContext(Dispatchers.IO) {
                    container.distroRepository.ensurePrepared(distro)
                }
                if (prepareResult.isFailure) {
                    fail(prepareResult.exceptionOrNull()?.message ?: "Failed to prepare rootfs.")
                    return@launch
                }

                val rootfsDir = container.distroRepository.rootfsDir(distro)
                val builder = container.prootCommandBuilder
                val newSession = TerminalSession(
                    argv = builder.buildInteractiveCommand(rootfsDir).toTypedArray(),
                    environment = builder.buildEnvironment(builder.interactiveEnvironment(rootfsDir))
                        .map { (key, value) -> "$key=$value" }
                        .toTypedArray(),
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
                                state.copy(snapshot = snapshot, isRunning = false, exitCode = event.exitCode)
                            }
                        }
                        is TerminalSession.Event.Error -> fail(event.message)
                    }
                }
            } finally {
                startJobActive = false
            }
        }
    }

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
        if (rows <= 0 || cols <= 0 || (rows == currentRows && cols == currentCols)) return
        currentRows = rows
        currentCols = cols
        emulator.resize(rows, cols)
        _uiState.update { it.copy(snapshot = emulator.snapshot()) }
        session?.let { activeSession ->
            scope.launch(Dispatchers.IO) { activeSession.resize(rows, cols) }
        }
    }

    fun startPortForward(guestPort: Int, hostPort: Int, exposure: PortForwardExposure) {
        scope.launch {
            val result = portForwarder.start(guestPort, hostPort, exposure)
            _uiState.update { it.copy(portForwardError = result.exceptionOrNull()?.message) }
        }
    }

    fun stopPortForward(id: String) {
        scope.launch {
            portForwarder.stop(id)
            _uiState.update { it.copy(portForwardError = null) }
        }
    }

    fun clearPortForwardError() {
        _uiState.update { it.copy(portForwardError = null) }
    }

    fun setKeepInBackground(enabled: Boolean) {
        _uiState.update { it.copy(keepInBackground = enabled) }
    }

    fun stop() {
        if (closed) return
        closed = true
        session?.close()
        session = null
        portForwarder.close()
        scope.cancel()
        _uiState.update {
            it.copy(
                isRunning = false,
                keepInBackground = false,
                portForwards = emptyList(),
            )
        }
    }

    fun distroId(): String? = sessionDistroId

    private fun fail(message: String) {
        val snapshot = emulator.feed("\r\n[Error] $message\r\n")
        _uiState.update { it.copy(snapshot = snapshot, isRunning = false, error = message) }
    }

    private companion object {
        const val INITIAL_ROWS = 24
        const val INITIAL_COLS = 80
    }
}
