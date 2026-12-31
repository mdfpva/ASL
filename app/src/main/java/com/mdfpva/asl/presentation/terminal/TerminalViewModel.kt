package com.mdfpva.asl.presentation.terminal

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.core.network.PortForwardRule
import com.mdfpva.asl.core.terminal.TerminalSnapshot
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
    val keepInBackground: Boolean = false,
)

class TerminalViewModel(
    private val context: Context,
    private val distro: Distro = DistroCatalog.alpine,
) : ViewModel() {
    private val _uiState = MutableStateFlow(TerminalUiState())
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    private var service: TerminalBackgroundService? = null
    private var runtime: TerminalRuntime? = null
    private var viewport: Pair<Int, Int>? = null
    private var stateJob: Job? = null
    private var isBound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val connectedService = (binder as? TerminalBackgroundService.LocalBinder)?.service() ?: return
            service = connectedService
            attach(connectedService)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            stateJob?.cancel()
            stateJob = null
            service = null
            runtime = null
            _uiState.value = _uiState.value.copy(
                isRunning = false,
                error = "The background terminal service disconnected.",
            )
        }
    }

    init {
        isBound = context.bindService(
            Intent(context, TerminalBackgroundService::class.java),
            connection,
            Context.BIND_AUTO_CREATE,
        )
        if (!isBound) {
            _uiState.value = _uiState.value.copy(
                isRunning = false,
                error = "Could not connect to the terminal service.",
            )
        }
    }

    private fun attach(connectedService: TerminalBackgroundService) {
        stateJob?.cancel()
        val next = connectedService.runtimeFor(distro)
        runtime = next
        // The first Compose measurement can precede the service connection.
        viewport?.let { (rows, cols) -> next.resize(rows, cols) }
        next.start(distro)
        stateJob = viewModelScope.launch {
            next.uiState.collect { _uiState.value = it }
        }
    }

    fun restart() {
        if (!_uiState.value.isRunning) service?.let(::attach)
    }

    fun sendInput(text: String) = runtime?.sendInput(text) ?: Unit
    fun sendCtrlC() = runtime?.sendCtrlC() ?: Unit
    fun sendTab() = runtime?.sendTab() ?: Unit
    fun sendEscape() = runtime?.sendEscape() ?: Unit
    fun resize(rows: Int, cols: Int) {
        if (rows <= 0 || cols <= 0) return
        viewport = rows to cols
        runtime?.resize(rows, cols)
    }

    fun clearTerminal() = runtime?.clearTerminal() ?: Unit

    fun startPortForward(guestPort: Int, hostPort: Int, exposure: PortForwardExposure) {
        runtime?.startPortForward(guestPort, hostPort, exposure)
    }

    fun stopPortForward(id: String) {
        runtime?.stopPortForward(id)
    }

    fun clearPortForwardError() {
        runtime?.clearPortForwardError()
    }

    fun setKeepInBackground(enabled: Boolean) {
        val action = if (enabled) {
            TerminalBackgroundService.ACTION_ENABLE_BACKGROUND
        } else {
            TerminalBackgroundService.ACTION_DISABLE_BACKGROUND
        }
        val intent = Intent(context, TerminalBackgroundService::class.java)
            .setAction(action)
            .putExtra(TerminalBackgroundService.EXTRA_DISTRO_ID, distro.id)
        if (enabled) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    override fun onCleared() {
        stateJob?.cancel()
        stateJob = null
        service?.releaseRuntime(distro.id)
        service = null
        runtime = null
        if (isBound) {
            context.unbindService(connection)
            isBound = false
        }
        super.onCleared()
    }

    companion object {
        fun factory(context: Context, distro: Distro): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { TerminalViewModel(context.applicationContext, distro) }
            }
    }
}
