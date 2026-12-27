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
    private var stateJob: Job? = null
    private var isBound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val connectedService = (binder as? TerminalBackgroundService.LocalBinder)?.service() ?: return
            service = connectedService
            val runtime = connectedService.runtime()
            runtime.start(distro)
            stateJob?.cancel()
            stateJob = viewModelScope.launch {
                runtime.uiState.collect { _uiState.value = it }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            stateJob?.cancel()
            stateJob = null
            service = null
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

    fun sendInput(text: String) = service?.runtime()?.sendInput(text) ?: Unit
    fun sendCtrlC() = service?.runtime()?.sendCtrlC() ?: Unit
    fun sendTab() = service?.runtime()?.sendTab() ?: Unit
    fun sendEscape() = service?.runtime()?.sendEscape() ?: Unit
    fun resize(rows: Int, cols: Int) = service?.runtime()?.resize(rows, cols) ?: Unit

    fun startPortForward(guestPort: Int, hostPort: Int, exposure: PortForwardExposure) {
        service?.runtime()?.startPortForward(guestPort, hostPort, exposure)
    }

    fun stopPortForward(id: String) {
        service?.runtime()?.stopPortForward(id)
    }

    fun clearPortForwardError() {
        service?.runtime()?.clearPortForwardError()
    }

    fun setKeepInBackground(enabled: Boolean) {
        val action = if (enabled) {
            TerminalBackgroundService.ACTION_ENABLE_BACKGROUND
        } else {
            TerminalBackgroundService.ACTION_DISABLE_BACKGROUND
        }
        val intent = Intent(context, TerminalBackgroundService::class.java).setAction(action)
        if (enabled) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    override fun onCleared() {
        stateJob?.cancel()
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
