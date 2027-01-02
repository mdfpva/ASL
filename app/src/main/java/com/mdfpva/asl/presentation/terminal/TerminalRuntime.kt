package com.mdfpva.asl.presentation.terminal

import android.util.Log
import com.mdfpva.asl.AppContainer
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.core.network.PortForwardRule
import com.mdfpva.asl.core.network.TcpPortForwarder
import com.mdfpva.asl.core.terminal.TerminalEmulator
import com.mdfpva.asl.core.terminal.TerminalSession
import com.mdfpva.asl.core.terminal.TerminalSnapshot
import com.mdfpva.asl.domain.model.Distro
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/**
 * Owns one terminal process, its persisted buffer, and its port forwards for
 * the lifetime of the bound/started [TerminalBackgroundService], rather than
 * the UI ViewModel.
 */
class TerminalRuntime(
    private val container: AppContainer,
    private val distroId: String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var emulator = TerminalEmulator(INITIAL_ROWS, INITIAL_COLS)
    private val historyStore = container.terminalHistoryStore
    private var session: TerminalSession? = null
    private var portForwarder = TcpPortForwarder()
    private var currentRows = INITIAL_ROWS
    private var currentCols = INITIAL_COLS
    private var startJobActive = false
    private var restored = false
    private var closed = false
    private var persistDirty = false
    private var persistJob: kotlinx.coroutines.Job? = null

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
        scope.launch {
            try {
                restorePersistedBuffer()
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
                    environment = builder.buildEnvironment(
                        builder.interactiveEnvironment(rootfsDir) +
                            mapOf(
                                "ASL_DISTRO_INSTANCE_ID" to distro.id,
                                "ASL_DISTRO_DEFINITION_ID" to distro.definitionId,
                                "ASL_DISTRO_ROOTFS" to rootfsDir.absolutePath,
                            ),
                    )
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
                            if (emulator.takeHistoryCleared()) {
                                enqueuePersist(clearFirst = true)
                            }
                            schedulePersist()
                        }
                        is TerminalSession.Event.Exited -> {
                            val snapshot = emulator.feed(
                                "\r\n[Process exited — code ${event.exitCode}]\r\n",
                            )
                            _uiState.update { state ->
                                state.copy(snapshot = snapshot, isRunning = false, exitCode = event.exitCode)
                            }
                            schedulePersist()
                        }
                        is TerminalSession.Event.Error -> fail(event.message)
                    }
                }
            } finally {
                startJobActive = false
            }
        }
    }

    private suspend fun restorePersistedBuffer() {
        if (restored) return
        restored = true
        // Load through the ordered persistence worker so a save queued by a
        // previous runtime for this distro completes before the new one loads.
        val saved = withContext(persistenceDispatcher) { historyStore.load(distroId) } ?: return
        emulator.restoreForNewShell(saved, currentRows, currentCols)
        _uiState.update { it.copy(snapshot = emulator.snapshot()) }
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
        // Keep the single TIOCSWINSZ ioctl in order with the grid during rapid pinches.
        session?.resize(rows, cols)
    }

    fun clearTerminal() {
        persistDirty = false
        persistJob?.cancel()
        persistJob = null
        val snapshot = emulator.clear(keepPrompt = _uiState.value.isRunning)
        emulator.takeHistoryCleared()
        _uiState.update { it.copy(snapshot = snapshot) }
        persistenceScope.launch {
            try {
                historyStore.clear(distroId)
            } catch (error: IOException) {
                Log.w(TAG, "Could not clear terminal history for $distroId", error)
            }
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
        persistDirty = false
        persistJob?.cancel()
        persistJob = null
        val cleared = emulator.takeHistoryCleared()
        val snapshot = emulator.persistableSnapshot()
        enqueuePersist(clearFirst = cleared, snapshot = snapshot)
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

    /** Stops the PTY and clears its saved buffer after pending persistence work. */
    suspend fun stopAndForgetHistory() {
        stop()
        withContext(persistenceDispatcher) {
            historyStore.clear(distroId)
        }
    }

    fun distroId(): String? = distroId

    private fun schedulePersist() {
        if (closed) return
        persistDirty = true
        if (persistJob?.isActive == true) return
        persistJob = scope.launch {
            while (persistDirty && !closed) {
                persistDirty = false
                delay(PERSIST_DELAY_MS)
                if (closed) break
                enqueuePersist(clearFirst = false)
            }
        }
    }

    private fun enqueuePersist(
        clearFirst: Boolean,
        snapshot: TerminalSnapshot = emulator.persistableSnapshot(),
    ) {
        persistenceScope.launch {
            try {
                if (clearFirst) historyStore.clear(distroId)
                if (snapshot.plainText().isNotBlank()) {
                    historyStore.save(distroId, snapshot)
                } else {
                    historyStore.clear(distroId)
                }
            } catch (error: IOException) {
                Log.w(TAG, "Could not persist terminal history for $distroId", error)
            }
        }
    }

    private fun fail(message: String) {
        val snapshot = emulator.feed("\r\n[Error] $message\r\n")
        _uiState.update { it.copy(snapshot = snapshot, isRunning = false, error = message) }
        schedulePersist()
    }

    private companion object {
        const val INITIAL_ROWS = 24
        const val INITIAL_COLS = 80
        const val PERSIST_DELAY_MS = 250L
        const val TAG = "TerminalRuntime"

        /**
         * Single ordered worker for history writes/clears so a clear cannot be
         * overtaken by an older in-flight save of the same distro.
         */
        val persistenceDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "asl-terminal-history").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        val persistenceScope: CoroutineScope = CoroutineScope(
            SupervisorJob() + persistenceDispatcher,
        )
    }
}
