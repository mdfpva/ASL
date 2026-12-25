package com.mdfpva.wslandroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEmulatorTest {

    private val esc = "\u001b"

    @Test
    fun `texto simples e novas linhas`() {
        val emulator = TerminalEmulator(5, 20)
        assertEquals("hello\nworld", emulator.feed("hello\nworld").plainText())
    }

    @Test
    fun `retorno de carro sobrescreve a linha`() {
        val emulator = TerminalEmulator(5, 20)
        val snapshot = emulator.feed("10%\r50%\r100%\n")
        assertEquals("100%", snapshot.plainText())
        assertEquals(1, snapshot.cursorRow)
        assertEquals(0, snapshot.cursorCol)
    }

    @Test
    fun `backspace recua o cursor`() {
        val emulator = TerminalEmulator(5, 20)
        assertEquals("aXc", emulator.feed("abc\b\bX").plainText())
    }

    @Test
    fun `tabulacoes avancam ate ao proximo tab stop`() {
        val emulator = TerminalEmulator(5, 20)
        assertEquals("a       b", emulator.feed("a\tb").plainText())
    }

    @Test
    fun `cores SGR 16 256 e truecolor ficam nas celulas`() {
        val emulator = TerminalEmulator(3, 40)
        val snapshot = emulator.feed(
            "${esc}[31mA${esc}[38;5;196mB${esc}[38;2;1;2;3mC${esc}[0mD",
        )
        val row = snapshot.screen[0]
        assertEquals(0xFFCD0000.toInt(), row[0].fg)
        assertEquals(0xFFFF0000.toInt(), row[1].fg)
        assertEquals(0xFF010203.toInt(), row[2].fg)
        assertNull(row[3].fg)
        assertEquals("ABCD", snapshot.plainText())
    }

    @Test
    fun `atributos bold sublinhado italico e inverso`() {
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
    fun `sequencia ANSI dividida entre chunks`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("abc${esc}[")
        val snapshot = emulator.feed("31mok${esc}[0m")
        assertEquals("abcok", snapshot.plainText())
        assertEquals(0xFFCD0000.toInt(), snapshot.screen[0][3].fg)
    }

    @Test
    fun `remove sequencia OSC de titulo`() {
        val emulator = TerminalEmulator(3, 20)
        assertEquals("prompt", emulator.feed("${esc}]0;titulo\u0007prompt").plainText())
    }

    @Test
    fun `posicionamento absoluto e relativo do cursor`() {
        val emulator = TerminalEmulator(5, 20)
        emulator.feed("hello${esc}[2;3HX")
        assertEquals("hello\n  X", emulator.snapshot().plainText())

        emulator.feed("${esc}[1;4H${esc}[2DY")
        assertEquals("hYllo\n  X", emulator.snapshot().plainText())
    }

    @Test
    fun `K apaga do cursor para o fim da linha`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("abcdef\r${esc}[3C${esc}[K")
        assertEquals("abc", snapshot.plainText())
    }

    @Test
    fun `J com 2 limpa o ecra e H repoe o cursor`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("linha1\nlinha2${esc}[2J${esc}[Hnovo")
        assertEquals("novo", snapshot.plainText())
    }

    @Test
    fun `scrollback guarda linhas que saem do ecra`() {
        val emulator = TerminalEmulator(3, 10, maxScrollback = 10)
        val snapshot = emulator.feed("1\r\n2\r\n3\r\n4\r\n5")
        assertEquals("1\n2\n3\n4\n5", snapshot.plainText())
        assertEquals(2, snapshot.history.size)
        assertEquals(3, snapshot.screen.size)
    }

    @Test
    fun `scrollback respeita o limite maximo`() {
        val emulator = TerminalEmulator(2, 10, maxScrollback = 2)
        val snapshot = emulator.feed("1\r\n2\r\n3\r\n4\r\n5")
        assertEquals(2, snapshot.history.size)
        assertEquals("2\n3\n4\n5", snapshot.plainText())
    }

    @Test
    fun `ecra alternativo guarda e restaura o conteudo principal`() {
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
    fun `modo de teclas de aplicacao e cursor invisivel`() {
        val emulator = TerminalEmulator(3, 20)
        val snapshot = emulator.feed("${esc}[?1h${esc}[?25l")
        assertTrue(snapshot.appCursorKeys)
        assertFalse(snapshot.cursorVisible)
        val back = emulator.feed("${esc}[?1l${esc}[?25h")
        assertFalse(back.appCursorKeys)
        assertTrue(back.cursorVisible)
    }

    @Test
    fun `edicao de caracteres inserir apagar e limpar`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("abcdef${esc}[1;3H${esc}[2@")
        assertEquals("ab  cdef", emulator.snapshot().plainText())
        emulator.feed("${esc}[2P")
        assertEquals("abcdef", emulator.snapshot().plainText())
        emulator.feed("${esc}[2X")
        assertEquals("ab  ef", emulator.snapshot().plainText())
    }

    @Test
    fun `resize preserva conteudo e redimensiona a grelha`() {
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
    fun `reset ESC c limpa o ecra`() {
        val emulator = TerminalEmulator(3, 20)
        emulator.feed("linha")
        emulator.feed("${esc}c")
        assertEquals("", emulator.snapshot().plainText())
        assertEquals("ok", emulator.feed("ok").plainText())
    }

    @Test
    fun `regiao de scroll nao mexe nas linhas exteriores`() {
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
    fun `resize para menos preserva cursor e linhas de topo no historico`() {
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
    fun `abrir e fechar teclado restaura o ecra`() {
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
    fun `resize no ecra alternativo mantem cursor visivel`() {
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
    fun `resize de colunas faz reflow e preserva o conteudo`() {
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
    fun `reflow de colunas mantem historico ligado por soft wrap`() {
        val emulator = TerminalEmulator(2, 10)
        emulator.feed("0123456789AB")
        emulator.resize(2, 5)
        val snapshot = emulator.snapshot()
        assertEquals("01234\n56789\nAB", snapshot.plainText())
        assertEquals("AB", snapshot.screen[snapshot.cursorRow].joinToString("") { it.ch.toString() }.trimEnd())
        assertEquals(2, snapshot.cursorCol)
    }
}
