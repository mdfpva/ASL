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
    fun `preparation preserves custom networking and preload entries across restarts`() {
        val root = tempDir("asl-preparation")
        val libc = File(root, "usr/lib/aarch64-linux-gnu/libc.so.6")
        libc.parentFile!!.mkdirs()
        libc.writeText("fake libc")
        val extractor = RootfsExtractor(compatLibrary = { byteArrayOf(1) })
        extractor.prepareRootfs(root, freshInstall = true)
        File(root, "etc/hosts").writeText("127.0.0.1 custom")
        File(root, "etc/resolv.conf").writeText("nameserver 127.0.0.1")
        File(root, "etc/ld.so.preload").writeText("/custom.so\n")
        repeat(2) { extractor.prepareRootfs(root) }
        assertEquals("127.0.0.1 custom", File(root, "etc/hosts").readText())
        assertEquals("nameserver 127.0.0.1", File(root, "etc/resolv.conf").readText())
        assertEquals("/usr/local/lib/liblinkfix.so\n/custom.so\n", File(root, "etc/ld.so.preload").readText())
    }

    @Test
    fun `preparation creates separate storage and always shared home shortcuts`() {
        val root = tempDir("asl-shared-shortcuts")

        RootfsExtractor().prepareRootfs(root, freshInstall = true)

        assertTrue(Files.isSymbolicLink(File(root, "root/storage").toPath()))
        assertEquals(
            "/mnt/android_storage",
            Files.readSymbolicLink(File(root, "root/storage").toPath()).toString(),
        )
        assertTrue(Files.isSymbolicLink(File(root, "root/shared").toPath()))
        assertEquals(
            "/shared",
            Files.readSymbolicLink(File(root, "root/shared").toPath()).toString(),
        )
    }

    @Test
    fun `preparation refuses linked configuration directories`() {
        val root = tempDir("asl-link")
        val outside = tempDir("asl-outside")
        Files.createSymbolicLink(File(root, "etc").toPath(), outside.toPath())
        assertTrue(runCatching { RootfsExtractor().prepareRootfs(root) }.isFailure)
        assertTrue(outside.list()!!.isEmpty())
    }

    @Test
    fun `fresh configuration replaces symlink itself without modifying its target`() {
        val root = tempDir("asl-config-link")
        val outside = File(tempDir("asl-config-target"), "hosts").apply { writeText("keep") }
        File(root, "etc").mkdirs()
        Files.createSymbolicLink(File(root, "etc/hosts").toPath(), outside.toPath())
        RootfsExtractor().prepareRootfs(root, freshInstall = true)
        assertTrue(Files.isRegularFile(File(root, "etc/hosts").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertEquals("keep", outside.readText())
    }

    @Test
    fun `extraction refuses existing directories without clearing files`() {
        val root = tempDir("asl-existing")
        val notes = File(root, "notes").apply { writeText("keep") }
        val result = runCatching {
            runBlocking { RootfsExtractor().extract(File(root, "missing"), root).collect {} }
        }
        assertTrue(result.isFailure)
        assertEquals("keep", notes.readText())
    }

    @Test
    fun `archive hard link source cannot traverse a linked parent`() {
        val dir = tempDir("asl-archive-parent")
        val archive = File(dir, "rootfs.tar.gz")
        val target = File(dir, "original").apply { writeText("keep") }
        val link = TarArchiveEntry("linked", TarConstants.LF_SYMLINK).apply { linkName = dir.absolutePath }
        val copy = TarArchiveEntry("copy", TarConstants.LF_LINK).apply { linkName = "linked/original" }
        writeTarGz(archive, listOf(link to null, copy to null))
        val root = File(dir, "rootfs")
        val result = runCatching { runBlocking { RootfsExtractor().extract(archive, root).collect {} } }
        assertTrue(result.exceptionOrNull() is java.io.IOException)
        assertFalse(File(root, "copy").exists())
        assertEquals("keep", target.readText())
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
