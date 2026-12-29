package com.mdfpva.asl.core.rootfs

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
    fun `hard link in tar is extracted as a copy with the same contents`() {
        val dir = tempDir("asl-extract")
        val archive = File(dir, "rootfs.tar.gz")
        val content = "binary contents\n".toByteArray()
        val target = TarArchiveEntry("bin/tool").apply { mode = 0b111_101_101 }
        // Explicit hard-link flag (LF_LINK) with linkName set to the target.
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
    fun `prepareRootfs injects hard-link compatibility into glibc rootfs`() {
        val rootfs = tempDir("asl-glibc")
        val libc = File(rootfs, "usr/lib/aarch64-linux-gnu/libc.so.6")
        libc.parentFile?.mkdirs()
        libc.writeText("fake libc")
        val compat = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())

        RootfsExtractor(
            compatLibrary = { compat },
            apkCompatLibrary = { error("Alpine compatibility must not be requested for glibc") },
        ).prepareRootfs(rootfs)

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
    fun `prepareRootfs does not inject compatibility into non-Alpine musl rootfs`() {
        val rootfs = tempDir("asl-musl")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/busybox").writeText("fake busybox")
        var glibcRequested = false
        var apkRequested = false

        RootfsExtractor(
            compatLibrary = {
                glibcRequested = true
                byteArrayOf(1)
            },
            apkCompatLibrary = {
                apkRequested = true
                byteArrayOf(1)
            },
        ).prepareRootfs(rootfs)

        assertFalse(glibcRequested)
        assertFalse(apkRequested)
        assertFalse(File(rootfs, "etc/ld.so.preload").exists())
        assertFalse(File(rootfs, "usr/local/lib/liblinkfix.so").exists())
        assertFalse(File(rootfs, "usr/local/lib/asl/libapkprootfix.so").exists())
        assertFalse(File(rootfs, "usr/local/sbin/apk").exists())
    }

    @Test
    fun `prepareRootfs installs Alpine apk compatibility into Alpine rootfs`() {
        val rootfs = tempDir("asl-alpine")
        File(rootfs, "etc/apk").mkdirs()
        File(rootfs, "etc/alpine-release").writeText("3.25.1\n")
        val repositories = File(rootfs, "etc/apk/repositories")
        repositories.writeText("https://example.invalid/main\n")
        val shim = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())

        RootfsExtractor(
            compatLibrary = { error("glibc compatibility must not be requested for Alpine") },
            apkCompatLibrary = { shim },
        ).prepareRootfs(rootfs)

        val library = File(rootfs, "usr/local/lib/asl/libapkprootfix.so")
        assertArrayEquals(shim, library.readBytes())
        val wrapper = File(rootfs, "usr/local/sbin/apk")
        assertTrue(wrapper.isFile)
        val script = wrapper.readText()
        assertTrue(script.startsWith("#!/bin/sh\n"))
        assertTrue(script.contains("LD_PRELOAD=\"/usr/local/lib/asl/libapkprootfix.so"))
        assertTrue(script.contains("exec /sbin/apk \"\$@\""))
        assertFalse(File(rootfs, "etc/ld.so.preload").exists())
        assertEquals("https://example.invalid/main\n", repositories.readText())
    }

    @Test
    fun `prepareRootfs refreshes Alpine compatibility on existing installs`() {
        val rootfs = tempDir("asl-alpine-existing")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/alpine-release").writeText("3.25.1\n")

        RootfsExtractor(apkCompatLibrary = { "old shim".toByteArray() }).prepareRootfs(rootfs)
        RootfsExtractor(apkCompatLibrary = { "new shim".toByteArray() }).prepareRootfs(rootfs)

        val library = File(rootfs, "usr/local/lib/asl/libapkprootfix.so")
        assertArrayEquals("new shim".toByteArray(), library.readBytes())
        assertTrue(File(rootfs, "usr/local/sbin/apk").isFile)
    }

    @Test
    fun `configures sshd defaults for a newly installed rootfs`() {
        val rootfs = tempDir("asl-sshd")
        val config = File(rootfs, "etc/ssh/sshd_config")
        config.parentFile?.mkdirs()
        config.writeText("Port 22\nPermitRootLogin prohibit-password\n")

        RootfsExtractor().configureSshdDefaults(rootfs)

        assertEquals(
            """
                # High port required by PRoot (no real root privileges)
                Port 8022
                ListenAddress 0.0.0.0

                # Authentication
                PermitRootLogin yes
                PasswordAuthentication yes
                PubkeyAuthentication yes

                # Required PRoot compatibility settings
                UsePAM no
                StrictModes no

                # Keep connections alive and avoid drops
                ClientAliveInterval 60
                ClientAliveCountMax 3

                # File transfer support (SFTP/SCP)
                Subsystem sftp internal-sftp
            """.trimIndent() + "\n",
            config.readText(),
        )

        config.writeText("User-defined SSH configuration\n")
        RootfsExtractor().prepareRootfs(rootfs)
        assertEquals("User-defined SSH configuration\n", config.readText())
    }
}
