package com.mdfpva.wslandroid.core.rootfs

import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class RootfsExtractorTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun writeTarGz(
        archive: File,
        entries: List<Pair<TarArchiveEntry, ByteArray?>>,
    ) {
        GZIPOutputStream(FileOutputStream(archive)).use { gzip ->
            TarArchiveOutputStream(gzip).use { tar ->
                for ((entry, content) in entries) {
                    if (content != null) entry.size = content.size.toLong()
                    tar.putArchiveEntry(entry)
                    if (content != null) tar.write(content)
                    tar.closeArchiveEntry()
                }
            }
        }
    }

    @Test
    fun `hard link em tar e extraido como copia com o mesmo conteudo`() {
        val dir = tempDir("wslandroid-extract")
        val archive = File(dir, "rootfs.tar.gz")
        val content = "conteudo do binario\n".toByteArray()
        val target = TarArchiveEntry("bin/tool").apply { mode = 0b111_101_101 }
        // Flag explícita de hard link (LF_LINK) com linkName para o alvo.
        val hardLink = TarArchiveEntry("bin/tool-copia", TarConstants.LF_LINK).apply {
            linkName = "bin/tool"
        }
        writeTarGz(archive, listOf(target to content, hardLink to null))

        val rootfs = File(dir, "rootfs")
        runBlocking { RootfsExtractor().extract(archive, rootfs).collect { } }

        val extracted = File(rootfs, "bin/tool")
        val copied = File(rootfs, "bin/tool-copia")
        assertTrue(extracted.isFile)
        assertTrue(copied.isFile)
        assertArrayEquals(content, copied.readBytes())
    }

    @Test
    fun `prepareRootfs injeta compat de hard links em rootfs glibc`() {
        val rootfs = tempDir("wslandroid-glibc")
        val libc = File(rootfs, "usr/lib/aarch64-linux-gnu/libc.so.6")
        libc.parentFile?.mkdirs()
        libc.writeText("fake libc")
        val compat = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())

        RootfsExtractor(compatLibrary = { compat }).prepareRootfs(rootfs)

        val library = File(rootfs, "usr/local/lib/liblinkfix.so")
        assertTrue(library.isFile)
        assertArrayEquals(compat, library.readBytes())
        val preload = File(rootfs, "etc/ld.so.preload")
        assertTrue(preload.isFile)
        assertEquals("/usr/local/lib/liblinkfix.so\n", preload.readText())
        assertTrue(File(rootfs, "etc/resolv.conf").isFile)
        assertTrue(File(rootfs, "etc/hosts").isFile)
        assertTrue(File(rootfs, "tmp").isDirectory)
        assertTrue(File(rootfs, "mnt/android_storage").isDirectory)
    }

    @Test
    fun `prepareRootfs nao injeta compat em rootfs musl`() {
        val rootfs = tempDir("wslandroid-alpine")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/busybox").writeText("fake busybox")
        var requested = false

        RootfsExtractor(compatLibrary = {
            requested = true
            byteArrayOf(1)
        }).prepareRootfs(rootfs)

        assertFalse(requested)
        assertFalse(File(rootfs, "etc/ld.so.preload").exists())
        assertFalse(File(rootfs, "usr/local/lib/liblinkfix.so").exists())
    }
}
