package com.mdfpva.wslandroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalTextBufferTest {

    private val esc = "\u001b"

    @Test
    fun `texto simples e novas linhas`() {
        val buffer = TerminalTextBuffer()
        assertEquals("hello\nworld", buffer.append("hello\nworld"))
    }

    @Test
    fun `retorno de carro sobrescreve a linha`() {
        val buffer = TerminalTextBuffer()
        assertEquals("100%\n", buffer.append("10%\r50%\r100%\n"))
    }

    @Test
    fun `backspace recua o cursor`() {
        val buffer = TerminalTextBuffer()
        assertEquals("aXc", buffer.append("abc\b\bX"))
    }

    @Test
    fun `remove cores ANSI CSI`() {
        val buffer = TerminalTextBuffer()
        assertEquals("red plain", buffer.append("${esc}[31mred${esc}[0m plain"))
    }

    @Test
    fun `sequencia ANSI dividida entre chunks`() {
        val buffer = TerminalTextBuffer()
        assertEquals("abc", buffer.append("abc${esc}["))
        assertEquals("abcok", buffer.append("31mok${esc}[0m"))
    }

    @Test
    fun `remove sequencia OSC de titulo`() {
        val buffer = TerminalTextBuffer()
        assertEquals("prompt", buffer.append("${esc}]0;titulo\u0007prompt"))
    }

    @Test
    fun `K apaga do cursor para o fim da linha`() {
        val buffer = TerminalTextBuffer()
        assertEquals("abc", buffer.append("abcdef\r${esc}[3C${esc}[K"))
    }

    @Test
    fun `J com 2 limpa o ecra`() {
        val buffer = TerminalTextBuffer()
        assertEquals("novo", buffer.append("linha1\nlinha2${esc}[2Jnovo"))
    }

    @Test
    fun `limita o scrollback a maxLines`() {
        val buffer = TerminalTextBuffer(maxLines = 3)
        assertEquals("3\n4\n5", buffer.append("1\n2\n3\n4\n5"))
    }

    @Test
    fun `expande tabulacoes`() {
        val buffer = TerminalTextBuffer()
        assertEquals("a       b", buffer.append("a\tb"))
    }

    @Test
    fun `clear repoe o estado`() {
        val buffer = TerminalTextBuffer()
        buffer.append("linha\noutra")
        buffer.clear()
        assertEquals("", buffer.snapshot())
        assertEquals("ok", buffer.append("ok"))
    }
}
