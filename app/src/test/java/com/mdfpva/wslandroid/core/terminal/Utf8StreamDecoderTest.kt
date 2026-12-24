package com.mdfpva.wslandroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class Utf8StreamDecoderTest {

    @Test
    fun `caractere multibyte dividido em dois reads`() {
        val decoder = Utf8StreamDecoder()
        val bytes = "olá".toByteArray(Charsets.UTF_8) // 6 bytes: 'á' ocupa 2
        val first = decoder.decode(bytes, 0, 3)
        val second = decoder.decode(bytes, 3, bytes.size - 3)
        assertEquals("ol", first)
        assertEquals("á", second)
    }

    @Test
    fun `emoji de 4 bytes dividido ao meio`() {
        val decoder = Utf8StreamDecoder()
        val bytes = "a\uD83D\uDE00b".toByteArray(Charsets.UTF_8)
        var result = ""
        for (byte in bytes) {
            result += decoder.decode(byteArrayOf(byte), 0, 1)
        }
        assertEquals("a\uD83D\uDE00b", result)
    }

    @Test
    fun `ascii simples`() {
        val decoder = Utf8StreamDecoder()
        val bytes = "alpine:~# ".toByteArray(Charsets.UTF_8)
        assertEquals("alpine:~# ", decoder.decode(bytes, 0, bytes.size))
    }
}
