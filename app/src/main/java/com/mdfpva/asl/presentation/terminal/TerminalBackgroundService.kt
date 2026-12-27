package com.mdfpva.asl.presentation.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mdfpva.asl.AslApplication
import com.mdfpva.asl.MainActivity
import com.mdfpva.asl.R
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.domain.model.DistroCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class TerminalBackgroundService : Service() {
    inner class LocalBinder : Binder() {
        fun service(): TerminalBackgroundService = this@TerminalBackgroundService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var runtime: TerminalRuntime
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        val container = (application as AslApplication).container
        runtime = TerminalRuntime(container)
        createNotificationChannel()
        serviceScope.launch {
            runtime.uiState
                .map { it.portForwards }
                .distinctUntilChanged()
                .collect {
                    if (foreground) {
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIFICATION_ID, buildNotification())
                    }
                }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENABLE_BACKGROUND -> {
                startForeground(NOTIFICATION_ID, buildNotification())
                foreground = true
                runtime.setKeepInBackground(true)
            }
            ACTION_DISABLE_BACKGROUND -> {
                runtime.setKeepInBackground(false)
                foreground = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
            ACTION_STOP_SESSION -> {
                runtime.stop()
                foreground = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runtime.stop()
        super.onDestroy()
    }

    fun runtime(): TerminalRuntime = runtime

    private fun buildNotification(): Notification {
        val state = runtime.uiState.value
        val distro = runtime.distroId()?.let(DistroCatalog::byId)
        val distroName = distro?.displayName ?: getString(R.string.app_name)
        val forwardCount = state.portForwards.size
        val networkCount = state.portForwards.count {
            it.exposure == PortForwardExposure.LOCAL_NETWORK
        }
        val forwardSummary = when (forwardCount) {
            0 -> "No TCP ports forwarded"
            1 -> "1 TCP port forwarded"
            else -> "$forwardCount TCP ports forwarded"
        } + if (networkCount > 0) " · $networkCount exposed to local network" else ""
        val forwardDetails = state.portForwards.joinToString(separator = "\n") { rule ->
            val exposure = if (
                rule.exposure == PortForwardExposure.LOCAL_NETWORK
            ) {
                "local network"
            } else {
                "device only"
            }
            "Android ${rule.hostPort} → Linux ${rule.guestPort} ($exposure)"
        }
        val openIntent = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TERMINAL_DISTRO, runtime.distroId())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            OPEN_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, TerminalBackgroundService::class.java)
            .setAction(ACTION_STOP_SESSION)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("$distroName terminal is running")
            .setContentText(forwardSummary)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    if (forwardDetails.isEmpty()) forwardSummary else "$forwardSummary\n$forwardDetails",
                ),
            )
            .setContentIntent(openPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop session", stopPendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background terminal",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows when a Linux terminal and its port forwards keep running in background."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_ENABLE_BACKGROUND = "com.mdfpva.asl.action.ENABLE_TERMINAL_BACKGROUND"
        const val ACTION_DISABLE_BACKGROUND = "com.mdfpva.asl.action.DISABLE_TERMINAL_BACKGROUND"
        const val ACTION_STOP_SESSION = "com.mdfpva.asl.action.STOP_TERMINAL_SESSION"

        private const val CHANNEL_ID = "terminal_background"
        private const val NOTIFICATION_ID = 7301
        private const val OPEN_REQUEST_CODE = 7302
        private const val STOP_REQUEST_CODE = 7303
    }
}
