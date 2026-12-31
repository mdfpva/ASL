package com.mdfpva.asl.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalPromptTest {
    private val prompt = "root@localhost:~# "
    private val title = "\u001b]0;root@localhost: ~\u0007"

    private fun reopen(old: TerminalEmulator, rows: Int, cols: Int): TerminalEmulator {
        val saved = TerminalSnapshotCodec.decode(TerminalSnapshotCodec.encode(old.persistableSnapshot()))
        return TerminalEmulator().apply { restoreForNewShell(saved, rows, cols) }
    }

    @Test
    fun `real login and keyboard redraw sequences leave a single prompt after repeated restarts`() {
        // Captured from the catalog login shells under PRoot on Android.
        for ((login, redraw, text) in listOf(
            Triple("\u001b[?2004h$title$prompt", "\r\u001b[K\r$title$prompt", prompt),
            Triple("\u001b[?2004h$prompt", "\r\u001b[K\r$prompt", prompt),
            Triple("localhost:~# \u001b[6n", "\rlocalhost:~# \u001b[J", "localhost:~# "),
        )) {
            var terminal = TerminalEmulator(37, 46)
            terminal.feed("${text}echo hello\r\nhello\r\n$login")
            repeat(5) {
                terminal = reopen(terminal, 24, 80)
                terminal.feed(login)
                for (height in listOf(37, 27, 18, 19, 37)) {
                    terminal.resize(height, 46)
                    redraw.forEach { terminal.feed(it.toString()) }
                    val screen = terminal.snapshot()
                    assertEquals("${text}echo hello\nhello\n${text.trimEnd()}", screen.plainText())
                    assertEquals(text.length, screen.cursorCol)
                }
            }
        }
    }

    @Test
    fun `legacy repeated idle prompts across scrollback are replaced only at the end`() {
        val old = TerminalEmulator(2, 40)
        old.feed("$prompt\r\n${prompt}pwd\r\n/root\r\n" + "$prompt\r\n".repeat(4) + prompt)
        val fresh = reopen(old, 8, 46)
        assertEquals("root@localhost:~#\n${prompt}pwd\n/root\nroot@localhost:~#", fresh.feed(prompt).plainText())
    }

    @Test
    fun `preserves pending commands output and text to the right of the cursor`() {
        for (line in listOf("${prompt}echo #", "${prompt}ls -l", "output # ", "ordinary text", "custom> ")) {
            val old = TerminalEmulator(4, 46)
            old.feed(line)
            old.feed("\r\u001b[${prompt.length}C")
            val fresh = reopen(old, 3, 42)
            assertEquals("${line.trimEnd()}\n${prompt.trimEnd()}", fresh.feed(prompt).plainText())
        }
    }

    @Test
    fun `handles a colored prompt wrapped across history and exact column boundaries`() {
        for (width in listOf(7, 9, 17, 18, 19, 46)) {
            val old = TerminalEmulator(2, width)
            old.feed("ok\r\n\u001b[32m$prompt\u001b[0m")
            val fresh = reopen(old, 6, 40)
            assertEquals("ok\n${prompt.trimEnd()}", fresh.feed(prompt).plainText())
        }
    }

    @Test
    fun `blank cursor line is reused without adding another newline`() {
        val old = TerminalEmulator(4, 46)
        old.feed("result\r\n")
        val fresh = reopen(old, 4, 46)
        assertEquals("result\n${prompt.trimEnd()}", fresh.feed(prompt).plainText())
    }

    @Test
    fun `simultaneous width and keyboard change keeps active line out of scrollback`() {
        val terminal = TerminalEmulator(37, 80)
        terminal.feed("result\r\n${prompt}echo hello")
        terminal.resize(18, 46)
        terminal.feed("\r\u001b[K\r$title${prompt}echo hello")
        terminal.resize(37, 46)
        assertEquals("result\n${prompt}echo hello", terminal.snapshot().plainText())
    }
}
