package com.mdfpva.wslandroid.core.rootfs

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class RootfsCompressionTest {

    private fun tarBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        TarArchiveOutputStream(out).use { tar ->
            val content = "olá rootfs\n".toByteArray(Charsets.UTF_8)
            val entry = TarArchiveEntry("etc/alpine-release")
            entry.size = content.size.toLong()
            tar.putArchiveEntry(entry)
            tar.write(content)
            tar.closeArchiveEntry()
        }
        return out.toByteArray()
    }

    private fun writeTemp(name: String, bytes: ByteArray): File {
        val dir = Files.createTempDirectory("wslandroid-compress").toFile()
        return File(dir, name).apply { writeBytes(bytes) }
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun xz(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        XZCompressorOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun readFirstEntryContent(archive: File): Pair<String, String> {
        RootfsCompression.open(archive).use { decompressed ->
            TarArchiveInputStream(decompressed).use { tar ->
                val entry = tar.nextEntry!!
                return entry.name to tar.readBytes().decodeToString()
            }
        }
    }

    @Test
    fun `abre tar gz pelo magic number`() {
        val file = writeTemp("rootfs.tar.gz", gzip(tarBytes()))
        val (name, content) = readFirstEntryContent(file)
        assertEquals("etc/alpine-release", name)
        assertEquals("olá rootfs\n", content)
    }

    @Test
    fun `abre tar xz pelo magic number`() {
        val file = writeTemp("rootfs.tar.xz", xz(tarBytes()))
        val (name, content) = readFirstEntryContent(file)
        assertEquals("etc/alpine-release", name)
        assertEquals("olá rootfs\n", content)
    }

    @Test
    fun `deteta formato mesmo com extensao errada`() {
        val file = writeTemp("rootfs.tar.gz", xz(tarBytes()))
        val (name, _) = readFirstEntryContent(file)
        assertEquals("etc/alpine-release", name)
    }

    @Test
    fun `rejeita formato desconhecido`() {
        val file = writeTemp("rootfs.tar", tarBytes())
        assertThrows(IOException::class.java) {
            RootfsCompression.open(file).use { it.read() }
        }
    }
}
