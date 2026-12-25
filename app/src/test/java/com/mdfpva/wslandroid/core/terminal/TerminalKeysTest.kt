package com.mdfpva.wslandroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeysTest {

    @Test
    fun `ctrl mapeia letras e simbolos`() {
        assertEquals("\u0001", TerminalKeys.ctrlChar('a'))
        assertEquals("\u0003", TerminalKeys.ctrlChar('C'))
        assertEquals("\u001a", TerminalKeys.ctrlChar('z'))
        assertEquals("\u001b", TerminalKeys.ctrlChar('['))
        assertEquals("\u007f", TerminalKeys.ctrlChar('?'))
        assertNull(TerminalKeys.ctrlChar('1'))
    }

    @Test
    fun `encodeText aplica ctrl so quando armado`() {
        assertEquals("\u0003", TerminalKeys.encodeText("c", ctrlActive = true))
        assertEquals("c", TerminalKeys.encodeText("c", ctrlActive = false))
        assertEquals("hello", TerminalKeys.encodeText("hello", ctrlActive = false))
    }

    @Test
    fun `novas linhas sao normalizadas para CR`() {
        assertEquals("\r", TerminalKeys.normalizeNewlines("\n"))
        assertEquals("a\rb", TerminalKeys.normalizeNewlines("a\r\nb"))
    }

    @Test
    fun `setas usam CSI ou SS3 conforme o modo de aplicacao`() {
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
}
