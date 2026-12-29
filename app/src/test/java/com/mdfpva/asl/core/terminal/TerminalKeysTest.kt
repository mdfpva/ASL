package com.mdfpva.asl.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeysTest {

    @Test
    fun `ctrl maps letters and symbols`() {
        assertEquals("\u0001", TerminalKeys.ctrlChar('a'))
        assertEquals("\u0003", TerminalKeys.ctrlChar('C'))
        assertEquals("\u001a", TerminalKeys.ctrlChar('z'))
        assertEquals("\u001b", TerminalKeys.ctrlChar('['))
        assertEquals("\u007f", TerminalKeys.ctrlChar('?'))
        assertNull(TerminalKeys.ctrlChar('1'))
    }

    @Test
    fun `encodeText applies ctrl only when armed`() {
        assertEquals("\u0003", TerminalKeys.encodeText("c", ctrlActive = true))
        assertEquals("c", TerminalKeys.encodeText("c", ctrlActive = false))
        assertEquals("hello", TerminalKeys.encodeText("hello", ctrlActive = false))
    }

    @Test
    fun `newlines are normalized to CR`() {
        assertEquals("\r", TerminalKeys.normalizeNewlines("\n"))
        assertEquals("a\rb", TerminalKeys.normalizeNewlines("a\r\nb"))
    }

    @Test
    fun `arrows use CSI or SS3 depending on application mode`() {
        assertEquals("\u001b[A", TerminalKeys.arrow(TerminalKeys.Direction.UP, false))
        assertEquals("\u001bOD", TerminalKeys.arrow(TerminalKeys.Direction.LEFT, true))
        assertEquals("\u001b[C", TerminalKeys.arrow(TerminalKeys.Direction.RIGHT, false))
    }

    @Test
    fun `teclas especiais`() {
        assertEquals("\u007f", TerminalKeys.backspace())
        assertEquals("\u001b[3~", TerminalKeys.delete())
        assertEquals("\r", TerminalKeys.enter())
        assertEquals("\u001b", TerminalKeys.escape())
        assertEquals("\t", TerminalKeys.tab())
        assertEquals("\u001b[Z", TerminalKeys.tab(shift = true))
        assertEquals("\u001bOH", TerminalKeys.home(appCursorKeys = true))
        assertEquals("\u001b[F", TerminalKeys.end(appCursorKeys = false))
    }
    @Test
    fun `alt and super apply meta prefix and combine with ctrl`() {
        assertEquals("\u001bc", TerminalKeys.encodeText("c", ctrlActive = false, altActive = true))
        assertEquals("\u001bx", TerminalKeys.encodeText("x", ctrlActive = false, superActive = true))
        assertEquals("\u001b\u0003", TerminalKeys.encodeText("c", ctrlActive = true, altActive = true))
        assertEquals("\u001b\u0003", TerminalKeys.encodeText("c", ctrlActive = true, superActive = true))
    }

    @Test
    fun `special keys use xterm modifier parameters`() {
        assertEquals(
            "\u001b[1;3A",
            TerminalKeys.arrow(TerminalKeys.Direction.UP, appCursorKeys = false, altActive = true),
        )
        assertEquals(
            "\u001b[1;5D",
            TerminalKeys.arrow(TerminalKeys.Direction.LEFT, appCursorKeys = true, ctrlActive = true),
        )
        assertEquals(
            "\u001b[1;9C",
            TerminalKeys.arrow(TerminalKeys.Direction.RIGHT, appCursorKeys = false, superActive = true),
        )
        assertEquals(
            "\u001b[1;7H",
            TerminalKeys.home(appCursorKeys = false, ctrlActive = true, altActive = true),
        )
        assertEquals(
            "\u001b[1;9F",
            TerminalKeys.end(appCursorKeys = true, superActive = true),
        )
        assertEquals(1, TerminalKeys.modifierParameter())
        assertEquals(16, TerminalKeys.modifierParameter(ctrlActive = true, altActive = true, superActive = true, shiftActive = true))
    }

    @Test
    fun `tilde keys encode modifiers`() {
        assertEquals("\u001b[5~", TerminalKeys.tildeKey(5))
        assertEquals("\u001b[3;5~", TerminalKeys.tildeKey(3, ctrlActive = true))
        assertEquals(
            "\u001b[6;11~",
            TerminalKeys.tildeKey(6, altActive = true, superActive = true),
        )
    }

}
