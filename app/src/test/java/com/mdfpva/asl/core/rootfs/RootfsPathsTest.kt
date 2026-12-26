package com.mdfpva.asl.core.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootfsPathsTest {

    @Test
    fun `removes dot-slash prefix`() {
        assertEquals("bin/sh", RootfsPaths.sanitizeEntryName("./bin/sh"))
        assertEquals("bin/busybox", RootfsPaths.sanitizeEntryName("./bin/busybox"))
    }

    @Test
    fun `normalizes duplicate slashes and dot segments`() {
        assertEquals("a/b", RootfsPaths.sanitizeEntryName("a//b/"))
        assertEquals("a/b", RootfsPaths.sanitizeEntryName("a/./b"))
    }

    @Test
    fun `rejects absolute paths`() {
        assertNull(RootfsPaths.sanitizeEntryName("/etc/passwd"))
        assertNull(RootfsPaths.sanitizeEntryName("/"))
    }

    @Test
    fun `rejects parent directory traversal`() {
        assertNull(RootfsPaths.sanitizeEntryName("../evil"))
        assertNull(RootfsPaths.sanitizeEntryName("a/../../evil"))
        assertNull(RootfsPaths.sanitizeEntryName("a/../b"))
    }

    @Test
    fun `rejects empty names and NUL`() {
        assertNull(RootfsPaths.sanitizeEntryName(""))
        assertNull(RootfsPaths.sanitizeEntryName("./"))
        assertNull(RootfsPaths.sanitizeEntryName("a/b\u0000c"))
    }
}
