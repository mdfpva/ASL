package com.mdfpva.asl.core.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileMimeTypeTest {
    @Test
    fun `does not mistake a hidden filename for an extension`() {
        assertEquals("", mimeLookupExtension(".bash_history"))
        assertEquals("", mimeLookupExtension(".profile"))
        assertEquals("json", mimeLookupExtension(".config.json"))
        assertEquals("txt", mimeLookupExtension("notes.txt"))
    }

    @Test
    fun `detects UTF-8 text and rejects binary or malformed samples`() {
        assertTrue(looksLikeUtf8Text("ls -la\nmake test\n".toByteArray()))
        assertTrue(looksLikeUtf8Text("ação\n".toByteArray(Charsets.UTF_8)))
        assertFalse(looksLikeUtf8Text(byteArrayOf(0x00, 0x01, 0x02)))
        assertFalse(looksLikeUtf8Text(byteArrayOf(0xc3.toByte(), 0x28)))
        assertFalse(looksLikeUtf8Text(byteArrayOf()))
    }
}
