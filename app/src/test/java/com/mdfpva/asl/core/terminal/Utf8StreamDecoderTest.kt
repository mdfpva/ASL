package com.mdfpva.asl.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class Utf8StreamDecoderTest {

    @Test
    fun `multibyte character split across two reads`() {
        val decoder = Utf8StreamDecoder()
        val bytes = "hello€".toByteArray(Charsets.UTF_8) // 8 bytes: '€' uses 3
        val first = decoder.decode(bytes, 0, 6)
        val second = decoder.decode(bytes, 6, bytes.size - 6)
        assertEquals("hello", first)
        assertEquals("€", second)
    }

    @Test
    fun `four-byte emoji split across reads`() {
        val decoder = Utf8StreamDecoder()
        val bytes = "a\uD83D\uDE00b".toByteArray(Charsets.UTF_8)
        var result = ""
        for (byte in bytes) {
            result += decoder.decode(byteArrayOf(byte), 0, 1)
        }
        assertEquals("a\uD83D\uDE00b", result)
    }

    @Test
    fun `plain ASCII`() {
        val decoder = Utf8StreamDecoder()
        val bytes = "alpine:~# ".toByteArray(Charsets.UTF_8)
        assertEquals("alpine:~# ", decoder.decode(bytes, 0, bytes.size))
    }
}
