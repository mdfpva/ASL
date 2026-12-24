package com.mdfpva.wslandroid.core.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootfsPathsTest {

    @Test
    fun `remove prefixo ponto-barra`() {
        assertEquals("bin/sh", RootfsPaths.sanitizeEntryName("./bin/sh"))
        assertEquals("bin/busybox", RootfsPaths.sanitizeEntryName("./bin/busybox"))
    }

    @Test
    fun `normaliza barras duplicadas e ponto`() {
        assertEquals("a/b", RootfsPaths.sanitizeEntryName("a//b/"))
        assertEquals("a/b", RootfsPaths.sanitizeEntryName("a/./b"))
    }

    @Test
    fun `rejeita caminhos absolutos`() {
        assertNull(RootfsPaths.sanitizeEntryName("/etc/passwd"))
        assertNull(RootfsPaths.sanitizeEntryName("/"))
    }

    @Test
    fun `rejeita travessia com ponto-ponto`() {
        assertNull(RootfsPaths.sanitizeEntryName("../evil"))
        assertNull(RootfsPaths.sanitizeEntryName("a/../../evil"))
        assertNull(RootfsPaths.sanitizeEntryName("a/../b"))
    }

    @Test
    fun `rejeita nomes vazios e NUL`() {
        assertNull(RootfsPaths.sanitizeEntryName(""))
        assertNull(RootfsPaths.sanitizeEntryName("./"))
        assertNull(RootfsPaths.sanitizeEntryName("a/b\u0000c"))
    }
}
