package com.mdfpva.asl.presentation.terminal

import com.mdfpva.asl.domain.model.DistroCatalog

/**
 * Keeps one terminal runtime per distro so opening one distro's terminal never
 * attaches the UI to another distro's running session.
 */
internal class TerminalRuntimeRegistry<T>(
    private val create: (distroId: String) -> T,
) {
    private val runtimes = linkedMapOf<String, T>()

    operator fun get(distroId: String): T? = runtimes[distroId]

    fun getOrCreate(distroId: String): T = runtimes.getOrPut(distroId) { create(distroId) }

    fun remove(distroId: String): T? = runtimes.remove(distroId)

    fun clear(): List<T> {
        val values = runtimes.values.toList()
        runtimes.clear()
        return values
    }
}

internal const val TERMINAL_NOTIFICATION_BASE_ID = 7301

/** Stable slot per catalog distro for notification and PendingIntent IDs. */
internal fun terminalSlot(distroId: String): Int =
    DistroCatalog.all.indexOfFirst { it.id == distroId }.coerceAtLeast(0)

internal fun terminalNotificationId(distroId: String): Int =
    TERMINAL_NOTIFICATION_BASE_ID + terminalSlot(distroId)
