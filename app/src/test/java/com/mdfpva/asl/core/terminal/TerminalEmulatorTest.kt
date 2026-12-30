package com.mdfpva.asl.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEmulatorTest {
    @Test
    fun `alternate screen accepts the last column after successive zoom changes`() {
        val terminal = TerminalEmulator(initialRows = 24, initialCols = 46)
        terminal.feed("shell prompt\u001b[?1049h")
        for (cols in listOf(80, 120, 160, 320, 46)) {
            terminal.resize(32, cols)
            val screen = terminal.feed("\u001b[2J\u001b[32;${cols - 3}HQuit")
            assertTrue(screen.altScreen)
            assertEquals("Quit", screen.screen.last().takeLast(4).joinToString("") { it.ch.toString() })
        }
        assertTrue(terminal.feed("\u001b[?1049l").plainText().contains("shell prompt"))
    }


    private val esc = "\u001b"

    @Test
    fun `plain text and newlines`() {
        val emulator = TerminalEmulator(5, 20)
        assertEquals("hello\nworld", emulator.feed("hello\nworld").plainText())
    }

    @Test
    fun `carriage return overwrites the line`() {
        val emulator = TerminalEmulator(5, 20)
        val snapshot = emulator.feed("10%\r50%\r100%\n")
        assertEquals("100%", snapshot.plainText())
        assertEquals(1, snapshot.cursorRow)
        assertEquals(0, snapshot.cursorCol)
    }

    @Test
    fun `backspace moves the cursor backward`() {
        val emulator = TerminalEmulator(5, 20)
        assertEquals("aXc", emulator.feed("abc\b\bX").plainText())
    }

    @Test
    fun `tabs advance to the next tab stop`() {
        val emulator = TerminalEmulator(5, 20)
        assertEquals("a       b", emulator.feed("a\tb").plainText())
    }

    @Test
    fun `SGR 16 256 and truecolor values are stored in cells`() {
        val emulator = TerminalEmulator(3, 40)
        val snapshot = emulator.feed(
            "${esc}[31mA${esc}[38;5;196mB${esc}[38;2;1;2;3mC${esc}[0mD",
        )
        val row = snapshot.screen[0]
        assertEquals(TerminalPalette.ansi(1), row[0].fg)
        assertEquals(0xFFFF0000.toInt(), row[1].fg)
        assertEquals(0xFF010203.toInt(), row[2].fg)
        assertNull(row[3].fg)
        assertEquals("ABCD", snapshot.plainText())
    }

    @Test
    fun `bold underline italic and reverse attributes`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("${esc}[1;3;4;7mX${esc}[0m")
        val cell = snapshot.screen[0][0]
        assertTrue(cell.bold)
        assertTrue(cell.italic)
        assertTrue(cell.underline)
        assertTrue(cell.reverse)
        assertFalse(snapshot.screen[0][1].bold)
    }

    @Test
    fun `ANSI sequence split across chunks`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("abc${esc}[")
        val snapshot = emulator.feed("31mok${esc}[0m")
        assertEquals("abcok", snapshot.plainText())
        assertEquals(TerminalPalette.ansi(1), snapshot.screen[0][3].fg)
    }

    @Test
    fun `removes OSC title sequence`() {
        val emulator = TerminalEmulator(3, 20)
        assertEquals("prompt", emulator.feed("${esc}]0;title\u0007prompt").plainText())
    }

    @Test
    fun `absolute and relative cursor positioning`() {
        val emulator = TerminalEmulator(5, 20)
        emulator.feed("hello${esc}[2;3HX")
        assertEquals("hello\n  X", emulator.snapshot().plainText())

        emulator.feed("${esc}[1;4H${esc}[2DY")
        assertEquals("hYllo\n  X", emulator.snapshot().plainText())
    }

    @Test
    fun `K erases from the cursor to the end of the line`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("abcdef\r${esc}[3C${esc}[K")
        assertEquals("abc", snapshot.plainText())
    }

    @Test
    fun `J with 2 clears the screen and H restores the cursor`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("linha1\nlinha2${esc}[2J${esc}[Hnovo")
        assertEquals("novo", snapshot.plainText())
    }

    @Test
    fun `scrollback stores lines that leave the screen`() {
        val emulator = TerminalEmulator(3, 10, maxScrollback = 10)
        val snapshot = emulator.feed("1\r\n2\r\n3\r\n4\r\n5")
        assertEquals("1\n2\n3\n4\n5", snapshot.plainText())
        assertEquals(2, snapshot.history.size)
        assertEquals(3, snapshot.screen.size)
    }

    @Test
    fun `scrollback respects the maximum limit`() {
        val emulator = TerminalEmulator(2, 10, maxScrollback = 2)
        val snapshot = emulator.feed("1\r\n2\r\n3\r\n4\r\n5")
        assertEquals(2, snapshot.history.size)
        assertEquals("2\n3\n4\n5", snapshot.plainText())
    }

    @Test
    fun `alternate screen saves and restores the main content`() {
        val emulator = TerminalEmulator(4, 20)
        emulator.feed("shell$")
        val alt = emulator.feed("${esc}[?1049h${esc}[2J${esc}[HALT")
        assertTrue(alt.altScreen)
        assertEquals("ALT", alt.plainText())

        val back = emulator.feed("${esc}[?1049l")
        assertFalse(back.altScreen)
        assertEquals("shell$", back.plainText())
        assertEquals(0, back.cursorRow)
        assertEquals(6, back.cursorCol)
    }

    @Test
    fun `application key mode and invisible cursor`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("${esc}[?1h${esc}[?25l")
        assertTrue(snapshot.appCursorKeys)
        assertFalse(snapshot.cursorVisible)
        val back = emulator.feed("${esc}[?1l${esc}[?25h")
        assertFalse(back.appCursorKeys)
        assertTrue(back.cursorVisible)
    }

    @Test
    fun `character editing inserts deletes and erases`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("abcdef${esc}[1;3H${esc}[2@")
        assertEquals("ab  cdef", emulator.snapshot().plainText())
        emulator.feed("${esc}[2P")
        assertEquals("abcdef", emulator.snapshot().plainText())
        emulator.feed("${esc}[2X")
        assertEquals("ab  ef", emulator.snapshot().plainText())
    }

    @Test
    fun `resize preserves content and resizes the grid`() {
        val emulator = TerminalEmulator(4, 10)
        emulator.feed("abc")
        emulator.resize(6, 20)
        val snapshot = emulator.snapshot()
        assertEquals(6, snapshot.screen.size)
        assertEquals(20, snapshot.screen[0].size)
        assertEquals("abc", snapshot.plainText())
        emulator.feed("\r\nX")
        assertEquals("abc\nX", emulator.snapshot().plainText())
    }

    @Test
    fun `ESC c reset clears the screen`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("line")
        emulator.feed("${esc}c")
        assertEquals("", emulator.snapshot().plainText())
        assertEquals("ok", emulator.feed("ok").plainText())
    }

    @Test
    fun `scroll region does not affect the lines outside it`() {
        val emulator = TerminalEmulator(4, 10)
        emulator.feed("top${esc}[2;3r${esc}[3;1H\nX")
        val rows = emulator.snapshot().screen.map { row ->
            row.joinToString("") { it.ch.toString() }.trimEnd()
        }
        assertEquals("top", rows[0])
        assertEquals("", rows[1])
        assertEquals("X", rows[2])
        assertEquals("", rows[3])
    }

    @Test
    fun `shrinking resize preserves cursor and moves top rows to scrollback`() {
        val emulator = TerminalEmulator(6, 20)
        emulator.feed("L0\r\nL1\r\nL2\r\nL3\r\nL4\r\nL5")
        emulator.resize(3, 20)
        val snapshot = emulator.snapshot()
        assertEquals(3, snapshot.screen.size)
        assertEquals(2, snapshot.cursorRow)
        assertEquals(2, snapshot.cursorCol)
        assertEquals("L0\nL1\nL2", snapshot.plainText().lines().take(3).joinToString("\n"))
        assertEquals("L0\nL1\nL2\nL3\nL4\nL5", snapshot.plainText())
    }

    @Test
    fun `opening and closing the keyboard restores the screen`() {
        val emulator = TerminalEmulator(6, 20)
        emulator.feed("L0\r\nL1\r\nL2\r\nL3\r\nL4\r\nL5")
        emulator.resize(3, 20)
        emulator.resize(6, 20)
        val snapshot = emulator.snapshot()
        assertEquals("L0\nL1\nL2\nL3\nL4\nL5", snapshot.plainText())
        assertEquals(5, snapshot.cursorRow)
        assertEquals(2, snapshot.cursorCol)
    }

    @Test
    fun `resize on alternate screen keeps the cursor visible`() {
        val emulator = TerminalEmulator(6, 20)
        emulator.feed("${esc}[?1049h${esc}[6;1HX")
        assertEquals(5, emulator.snapshot().cursorRow)
        emulator.resize(3, 20)
        val snapshot = emulator.snapshot()
        assertEquals(true, snapshot.altScreen)
        assertEquals(2, snapshot.cursorRow)
        assertEquals("X", snapshot.screen[2].joinToString("") { it.ch.toString() }.trimEnd())
    }

    @Test
    fun `column resize reflows and preserves content`() {
        val emulator = TerminalEmulator(4, 10)
        emulator.feed("abcdefghijklm")
        emulator.resize(4, 5)
        var snapshot = emulator.snapshot()
        assertEquals("abcde\nfghij\nklm", snapshot.plainText().trimEnd())
        assertEquals("klm", snapshot.screen[snapshot.cursorRow].joinToString("") { it.ch.toString() }.trimEnd())
        assertEquals(3, snapshot.cursorCol)

        emulator.resize(4, 10)
        snapshot = emulator.snapshot()
        assertEquals("abcdefghij\nklm", snapshot.plainText().trimEnd())
        assertEquals("klm", snapshot.screen[snapshot.cursorRow].joinToString("") { it.ch.toString() }.trimEnd())
        assertEquals(3, snapshot.cursorCol)
    }

    @Test
    fun `column reflow keeps soft-wrapped history lines connected`() {
        val emulator = TerminalEmulator(2, 10)
        emulator.feed("0123456789AB")
        emulator.resize(2, 5)
        val snapshot = emulator.snapshot()
        assertEquals("01234\n56789\nAB", snapshot.plainText())
        assertEquals("AB", snapshot.screen[snapshot.cursorRow].joinToString("") { it.ch.toString() }.trimEnd())
        assertEquals(2, snapshot.cursorCol)
    }
    @Test
    fun `ESC c reset reports cleared history`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("line")
        assertFalse(emulator.takeHistoryCleared())
        emulator.feed("${esc}c")
        assertTrue(emulator.takeHistoryCleared())
        assertFalse(emulator.takeHistoryCleared())
    }

    @Test
    fun `CSI 3J clears scrollback and reports cleared history`() {
        val emulator = TerminalEmulator(2, 10, maxScrollback = 10)
        emulator.feed("1\r\n2\r\n3\r\n4\r\n5")
        assertEquals(3, emulator.snapshot().history.size)
        assertFalse(emulator.takeHistoryCleared())
        val snapshot = emulator.feed("${esc}[3J")
        assertEquals(0, snapshot.history.size)
        assertEquals("4\n5", snapshot.plainText())
        assertTrue(emulator.takeHistoryCleared())
        assertFalse(emulator.takeHistoryCleared())
    }

    @Test
    fun `restore recovers buffer colors cursor and soft wraps`() {
        val original = TerminalEmulator(3, 10)
        original.feed("0123456789AB${esc}[38;5;196mXY${esc}[0m")
        val saved = original.persistableSnapshot()
        val restored = TerminalEmulator(5, 20)
        restored.restore(saved)

        val snapshot = restored.snapshot()
        assertEquals(saved.plainText(), snapshot.plainText())
        assertEquals(saved.cursorRow, snapshot.cursorRow)
        assertEquals(saved.cursorCol, snapshot.cursorCol)
        assertEquals(TerminalPalette.ansi(196), snapshot.screen[saved.cursorRow][2].fg)
        assertEquals(saved.screenWrapped, snapshot.screenWrapped)

        restored.resize(3, 5)
        assertEquals("01234\n56789\nABXY", restored.snapshot().plainText().trimEnd())
    }

    @Test
    fun `persistable snapshot keeps main buffer while alternate screen is active`() {
        val emulator = TerminalEmulator(4, 20)
        emulator.feed("shell content${esc}[?1049h${esc}[2J${esc}[HALT")
        assertTrue(emulator.snapshot().altScreen)

        val saved = emulator.persistableSnapshot()
        assertFalse(saved.altScreen)
        assertEquals("shell content", saved.plainText())
        assertEquals(0, saved.cursorRow)
        assertEquals(13, saved.cursorCol)
    }

    @Test
    fun `toolbar clear preserves the active prompt and cursor but removes previous commands`() {
        val emulator = TerminalEmulator(2, 40)
        emulator.feed("old\r\nprivate\r\n${esc}[32mroot@ubuntu:~# ${esc}[0m")
        val before = emulator.snapshot()
        val cleared = emulator.clear(keepPrompt = true)
        assertEquals("root@ubuntu:~#", cleared.plainText())
        assertEquals(before.screen.last(), cleared.screen.first())
        assertEquals(0, cleared.cursorRow)
        assertEquals(before.cursorCol, cleared.cursorCol)
        assertTrue(cleared.history.isEmpty())
        assertEquals("root@ubuntu:~# pwd", emulator.feed("pwd").plainText())
    }

    @Test
    fun `toolbar clear preserves pending shell input without executing it`() {
        val emulator = TerminalEmulator(3, 32)
        emulator.feed("old\r\nlocalhost:~# echo pending")
        assertEquals("localhost:~# echo pending", emulator.clear(keepPrompt = true).plainText())
        emulator.feed("\r\nordinary output")
        assertEquals("", emulator.clear(keepPrompt = true).plainText())
    }

    @Test
    fun `clear empties screen and scrollback`() {
        val emulator = TerminalEmulator(2, 10)
        emulator.feed("1\r\n2\r\n3\r\n4")
        val cleared = emulator.clear()
        assertEquals("", cleared.plainText())
        assertEquals(0, cleared.history.size)
        assertEquals(0, cleared.cursorRow)
        assertEquals(0, cleared.cursorCol)
    }

}
