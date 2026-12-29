package com.mdfpva.asl.core.terminal

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TerminalHistoryStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `saves loads and clears history per distro`() {
        val store = TerminalHistoryStore(temp.root)
        val snapshot = TerminalEmulator(2, 10).feed("hello\r\nworld")
        store.save("debian", snapshot)
        store.save("alpine", TerminalEmulator(2, 10).feed("alpine"))

        assertEquals("hello\nworld", store.load("debian")?.plainText())
        assertEquals("alpine", store.load("alpine")?.plainText())

        store.clear("debian")
        assertNull(store.load("debian"))
        assertEquals("alpine", store.load("alpine")?.plainText())
    }

    @Test
    fun `missing or corrupt history returns null`() {
        val store = TerminalHistoryStore(temp.root)
        assertNull(store.load("missing"))
        val file = File(temp.root, "broken.snapshot.gz")
        file.writeText("not gzip")
        assertNull(store.load("broken"))
        assertTrue(file.exists())
    }

    @Test
    fun `save leaves no temp files behind`() {
        val store = TerminalHistoryStore(temp.root)
        store.save("ubuntu", TerminalEmulator(2, 10).feed("ok"))
        val leftovers = temp.root.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertEquals(emptyList<String>(), leftovers.map { it.name })
    }
}
