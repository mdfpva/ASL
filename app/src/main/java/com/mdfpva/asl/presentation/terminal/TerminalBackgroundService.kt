package com.mdfpva.asl.presentation.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mdfpva.asl.AslApplication
import com.mdfpva.asl.MainActivity
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.domain.model.Distro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TerminalBackgroundService : Service() {
    inner class LocalBinder : Binder() {
        fun service(): TerminalBackgroundService = this@TerminalBackgroundService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runtimes = TerminalRuntimeRegistry<TerminalRuntime> { distroId ->
        TerminalRuntime(container, distroId)
    }
    private val runtimeJobs = mutableMapOf<String, Job>()
    private val backgroundDistros = linkedSetOf<String>()
    private val shownNotificationIds = mutableSetOf<Int>()
    private val notificationSlots = TerminalNotificationSlots()
    private var foreground = false
    private var foregroundNotificationId: Int? = null

    private val container get() = (application as AslApplication).container

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val distroId = intent?.getStringExtra(EXTRA_DISTRO_ID) ?: return START_NOT_STICKY
        when (intent.action) {
            ACTION_ENABLE_BACKGROUND -> {
                val distro = container.distroRepository.distroForInstance(distroId)
                    ?: return START_NOT_STICKY
                val runtime = runtimeFor(distro)
                runtime.setKeepInBackground(true)
                backgroundDistros.add(distro.id)
                syncNotifications()
            }
            ACTION_DISABLE_BACKGROUND -> {
                runtimes[distroId]?.setKeepInBackground(false)
                backgroundDistros.remove(distroId)
                syncNotifications()
                if (backgroundDistros.isEmpty()) stopSelf()
            }
            ACTION_STOP_SESSION -> {
                stopRuntime(distroId)
                if (backgroundDistros.isEmpty()) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        val manager = getSystemService(NotificationManager::class.java)
        shownNotificationIds.forEach(manager::cancel)
        shownNotificationIds.clear()
        runtimes.clear().forEach(TerminalRuntime::stop)
        runtimeJobs.clear()
        backgroundDistros.clear()
        foreground = false
        foregroundNotificationId = null
        super.onDestroy()
    }

    fun runtimeFor(distro: Distro): TerminalRuntime {
        val existing = runtimes[distro.id]
        if (existing != null) {
            if (existing.uiState.value.isRunning) return existing
            stopRuntime(distro.id)
        }
        val runtime = runtimes.getOrCreate(distro.id)
        runtimeJobs.remove(distro.id)?.cancel()
        runtimeJobs[distro.id] = serviceScope.launch {
            runtime.uiState
                .map { it.portForwards }
                .distinctUntilChanged()
                .collect { syncNotifications() }
        }
        return runtime
    }

    /**
     * Called when a terminal screen is closed. Background-enabled sessions stay
     * alive; foreground-only sessions are stopped so their process is not left
     * orphaned.
     */
    fun releaseRuntime(distroId: String) {
        if (backgroundDistros.contains(distroId)) return
        val runtime = runtimes[distroId] ?: return
        if (runtime.uiState.value.keepInBackground) return
        stopRuntime(distroId)
        if (backgroundDistros.isEmpty() && !foreground) stopSelf()
    }

    /** Stops an instance and clears its saved terminal buffer before deletion. */
    suspend fun stopSessionForDeletion(distroId: String) {
        runtimeJobs.remove(distroId)?.cancel()
        val runtime = runtimes.remove(distroId)
        backgroundDistros.remove(distroId)
        if (runtime != null) {
            runtime.stopAndForgetHistory()
        } else {
            container.terminalHistoryStore.clear(distroId)
        }
        syncNotifications()
        if (backgroundDistros.isEmpty() && !foreground) stopSelf()
    }

    private fun stopRuntime(distroId: String) {
        backgroundDistros.remove(distroId)
        runtimeJobs.remove(distroId)?.cancel()
        runtimes.remove(distroId)?.stop()
        syncNotifications()
    }

    private fun syncNotifications() {
        val manager = getSystemService(NotificationManager::class.java)
        if (backgroundDistros.isEmpty()) {
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                foreground = false
                foregroundNotificationId = null
            }
            shownNotificationIds.forEach(manager::cancel)
            shownNotificationIds.clear()
            return
        }

        val primaryDistroId = backgroundDistros.first()
        val primaryNotificationId = notificationSlots.notificationId(primaryDistroId)
        val primaryNotification = buildNotification(primaryDistroId)
        if (!foreground || foregroundNotificationId != primaryNotificationId) {
            startForeground(primaryNotificationId, primaryNotification)
            foreground = true
            foregroundNotificationId = primaryNotificationId
        } else {
            manager.notify(primaryNotificationId, primaryNotification)
        }
        shownNotificationIds.add(primaryNotificationId)

        backgroundDistros.drop(1).forEach { distroId ->
            val notificationId = notificationSlots.notificationId(distroId)
            manager.notify(notificationId, buildNotification(distroId))
            shownNotificationIds.add(notificationId)
        }

        val activeNotificationIds = backgroundDistros
            .mapTo(mutableSetOf(), notificationSlots::notificationId)
        val staleNotificationIds = shownNotificationIds - activeNotificationIds
        staleNotificationIds.forEach(manager::cancel)
        shownNotificationIds.removeAll(staleNotificationIds)
    }

    private fun buildNotification(distroId: String): Notification {
        val runtime = runtimes[distroId]
        val state = runtime?.uiState?.value ?: TerminalUiState()
        val distroName = container.distroRepository.distroForInstance(distroId)?.displayName
            ?: distroId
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
        val slot = notificationSlots.slotFor(distroId)
        val openIntent = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TERMINAL_DISTRO, distroId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            OPEN_REQUEST_CODE_BASE + slot,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, TerminalBackgroundService::class.java)
            .setAction(ACTION_STOP_SESSION)
            .putExtra(EXTRA_DISTRO_ID, distroId)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE_BASE + slot,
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
        const val EXTRA_DISTRO_ID = "com.mdfpva.asl.extra.TERMINAL_DISTRO_ID"

        private const val CHANNEL_ID = "terminal_background"
        private const val OPEN_REQUEST_CODE_BASE = 7400
        private const val STOP_REQUEST_CODE_BASE = 7500

        /**
         * Binds to the service so a running PTY is closed before its rootfs is
         * removed. Binding also handles the no-service-running case and clears
         * orphaned per-instance terminal history.
         */
        suspend fun stopSessionForDeletion(context: Context, distroId: String) {
            val appContext = context.applicationContext
            suspendCancellableCoroutine { continuation ->
                var bound = false
                lateinit var connection: android.content.ServiceConnection
                connection = object : android.content.ServiceConnection {
                    override fun onServiceConnected(name: android.content.ComponentName?, binder: IBinder?) {
                        val service = (binder as? LocalBinder)?.service()
                        if (service == null) {
                            if (continuation.isActive) continuation.resume(Unit)
                            appContext.unbindQuietly(this)
                            return
                        }
                        service.serviceScope.launch {
                            try {
                                service.stopSessionForDeletion(distroId)
                                if (continuation.isActive) continuation.resume(Unit)
                            } catch (error: Throwable) {
                                if (continuation.isActive) continuation.resumeWithException(error)
                            } finally {
                                if (bound) appContext.unbindQuietly(connection)
                            }
                        }
                    }

                    override fun onServiceDisconnected(name: android.content.ComponentName?) {
                        if (continuation.isActive) continuation.resume(Unit)
                        if (bound) appContext.unbindQuietly(this)
                    }
                }
                continuation.invokeOnCancellation {
                    if (bound) appContext.unbindQuietly(connection)
                }
                bound = runCatching {
                    appContext.bindService(
                        Intent(appContext, TerminalBackgroundService::class.java),
                        connection,
                        Context.BIND_AUTO_CREATE,
                    )
                }.getOrDefault(false)
                if (!bound && continuation.isActive) continuation.resume(Unit)
            }
        }
    }
}

private fun Context.unbindQuietly(connection: android.content.ServiceConnection) {
    try {
        unbindService(connection)
    } catch (_: IllegalArgumentException) {
        // A service callback and coroutine cancellation can race to unbind.
    }
}
