package com.mdfpva.asl.presentation.terminal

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

/** Collision-free notification slots for all instances seen by one service. */
internal class TerminalNotificationSlots {
    private val slots = linkedMapOf<String, Int>()
    private var nextSlot = 0

    fun slotFor(instanceId: String): Int = slots.getOrPut(instanceId) {
        check(nextSlot < Int.MAX_VALUE - TERMINAL_NOTIFICATION_BASE_ID) {
            "No terminal notification slots remain."
        }
        nextSlot++
    }

    fun notificationId(instanceId: String): Int =
        TERMINAL_NOTIFICATION_BASE_ID + slotFor(instanceId)
}
