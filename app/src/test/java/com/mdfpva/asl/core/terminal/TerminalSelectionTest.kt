package com.mdfpva.asl.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSelectionTest {

    private fun snapshotWith(lines: List<String>): TerminalSnapshot {
        val emulator = TerminalEmulator(initialRows = lines.size, initialCols = 60)
        emulator.feed(lines.joinToString("\r\n"))
        return emulator.snapshot()
    }

    @Test
    fun `selects the word under the cursor`() {
        val snapshot = snapshotWith(listOf("root@host:~# echo test"))
        val selection = wordSelectionAt(snapshot, 0, 18)!!
        assertEquals("test", selectedTerminalText(snapshot, selection))
    }

    @Test
    fun `selection across multiple lines ignores trailing spaces`() {
        val snapshot = snapshotWith(listOf("abc", "def", "ghi"))
        val selection = TerminalSelection(0, 1, 2, 2)
        assertEquals("bc\ndef\ngh", selectedTerminalText(snapshot, selection))
    }

    @Test
    fun `reversed selection is normalized`() {
        val snapshot = snapshotWith(listOf("abcdef"))
        val selection = TerminalSelection(0, 4, 0, 1)
        // focusCol is exclusive: [1, 4) -> "bcd"
        assertEquals("bcd", selectedTerminalText(snapshot, selection))
        assertTrue(selection.contains(0, 1))
        assertTrue(selection.contains(0, 3))
        assertFalse(selection.contains(0, 4))
    }

    @Test
    fun `seleciona espaco isolado`() {
        val snapshot = snapshotWith(listOf("ab cd"))
        val selection = wordSelectionAt(snapshot, 0, 2)!!
        assertEquals("", selectedTerminalText(snapshot, selection))
    }
    @Test
    fun `select all covers the whole buffer and trims trailing blanks`() {
        val snapshot = snapshotWith(listOf("abc", "de"))
        val selection = allTerminalSelection(snapshot)!!
        assertEquals(0, selection.anchorLine)
        assertEquals(0, selection.anchorCol)
        assertEquals(1, selection.focusLine)
        assertEquals(2, selection.focusCol)
        assertEquals("abc\nde", selectedTerminalText(snapshot, selection))
    }

    @Test
    fun `select all returns null for an empty buffer`() {
        val snapshot = snapshotWith(listOf(""))
        assertNull(allTerminalSelection(snapshot))
    }

}
