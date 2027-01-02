package com.mdfpva.asl.presentation.terminal

import com.mdfpva.asl.domain.model.DistroCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TerminalRuntimeRegistryTest {

    @Test
    fun `keeps separate runtimes per distro`() {
        val createdIds = mutableListOf<String>()
        val registry = TerminalRuntimeRegistry<Any> { distroId ->
            createdIds += distroId
            Any()
        }

        val debian = registry.getOrCreate(DistroCatalog.debian.id)
        val ubuntu = registry.getOrCreate(DistroCatalog.ubuntu.id)

        assertNotSame(debian, ubuntu)
        assertEquals(listOf("debian", "ubuntu"), createdIds)
        assertSame(debian, registry.getOrCreate(DistroCatalog.debian.id))
        assertEquals(listOf("debian", "ubuntu"), createdIds)

        assertSame(ubuntu, registry.remove(DistroCatalog.ubuntu.id))
        assertNull(registry[DistroCatalog.ubuntu.id])
        assertSame(debian, registry[DistroCatalog.debian.id])

        val remaining = registry.clear()
        assertEquals(listOf(debian), remaining)
        assertNull(registry[DistroCatalog.debian.id])
    }

    @Test
    fun `keeps separate runtimes for same-family instance IDs`() {
        val registry = TerminalRuntimeRegistry<Any> { Any() }
        val first = registry.getOrCreate("alpine-instance-a")
        val second = registry.getOrCreate("alpine-instance-b")

        assertNotSame(first, second)
        assertSame(first, registry["alpine-instance-a"])
        assertSame(second, registry["alpine-instance-b"])
    }

    @Test
    fun `assigns distinct notification ids to catalog distros`() {
        val slots = TerminalNotificationSlots()
        val ids = DistroCatalog.all.map { slots.notificationId(it.id) }

        assertEquals(DistroCatalog.all.size, ids.toSet().size)
    }

    @Test
    fun `assigns stable distinct notification ids to named instances`() {
        val slots = TerminalNotificationSlots()
        val firstId = "alpine-a59c8eba-1d92-4ec1-9e90"
        val secondId = "alpine-9976aa63-a727-46a1-9b83"
        val first = slots.notificationId(firstId)
        val second = slots.notificationId(secondId)

        assertEquals(first, slots.notificationId(firstId))
        org.junit.Assert.assertNotEquals(first, second)
    }
}
