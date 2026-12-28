package com.mdfpva.asl.data.repository

import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileDistroRepositoryTest {

    private val baseDir: File = Files.createTempDirectory("asl-repo").toFile()
    private val repo = FileDistroRepository(baseDir)

    @Test
    fun `uses each distro package manager to refresh indexes`() {
        assertEquals(
            "DEBIAN_FRONTEND=noninteractive apt-get update",
            packageIndexRefreshCommand(DistroCatalog.debian.id),
        )
        assertEquals(
            "DEBIAN_FRONTEND=noninteractive apt-get update",
            packageIndexRefreshCommand(DistroCatalog.ubuntu.id),
        )
        assertEquals("apk update", packageIndexRefreshCommand(DistroCatalog.alpine.id))
        assertNull(packageIndexRefreshCommand("unknown"))
    }

    private fun createInstalledTree(
        distro: Distro = DistroCatalog.alpine,
        version: String = distro.version,
    ): File {
        val rootfs = repo.rootfsDir(distro)
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/busybox").writeText("busybox")
        // Absolute dangling symlink, independent of host files.
        val hostTarget = File(baseDir, "missing-host-busybox").absoluteFile
        Files.createSymbolicLink(File(rootfs, "bin/sh").toPath(), hostTarget.toPath())
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/os-release").writeText("ID=${distro.id}\n")
        File(baseDir, "meta").mkdirs()
        File(baseDir, "meta/${distro.id}.version").writeText(version)
        return rootfs
    }

    @Test
    fun `not installed when marker does not exist`() {
        assertFalse(repo.isInstalled(DistroCatalog.alpine))
        assertFalse(repo.isInstalled(DistroCatalog.ubuntu))
    }

    @Test
    fun `installed with marker and shell even with a dangling symlink`() {
        val rootfs = createInstalledTree()
        // Confirm that the /bin/sh symlink does not resolve on the host (regression test).
        assertFalse(File(rootfs, "bin/sh").exists())
        assertTrue(repo.isInstalled(DistroCatalog.alpine))
    }

    @Test
    fun `not installed if marker version differs`() {
        createInstalledTree(version = "3.24.0")
        assertFalse(repo.isInstalled(DistroCatalog.alpine))
    }

    @Test
    fun `not installed without bin-sh`() {
        val rootfs = createInstalledTree()
        File(rootfs, "bin/sh").delete()
        assertFalse(repo.isInstalled(DistroCatalog.alpine))
    }

    @Test
    fun `not installed without etc-os-release`() {
        val rootfs = createInstalledTree()
        File(rootfs, "etc/os-release").delete()
        assertFalse(repo.isInstalled(DistroCatalog.alpine))
    }

    @Test
    fun `installedIds lists distros with a marker`() {
        assertTrue(repo.installedIds().isEmpty())

        createInstalledTree(DistroCatalog.alpine)
        createInstalledTree(DistroCatalog.ubuntu)

        assertEquals(setOf("alpine", "ubuntu"), repo.installedIds())
        assertTrue(repo.isInstalled(DistroCatalog.alpine))
        assertTrue(repo.isInstalled(DistroCatalog.ubuntu))
        assertFalse(repo.isInstalled(DistroCatalog.debian))
    }

    @Test
    fun `ensurePrepared applies glibc compatibility to a previously installed rootfs`() = runBlocking {
        val compat = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())
        val compatRepo = FileDistroRepository(baseDir, glibcCompatLibrary = { compat })
        val rootfs = createInstalledTree(DistroCatalog.ubuntu)
        val libc = File(rootfs, "usr/lib/aarch64-linux-gnu/libc.so.6")
        libc.parentFile?.mkdirs()
        libc.writeText("fake libc")

        val result = compatRepo.ensurePrepared(DistroCatalog.ubuntu)

        assertTrue(result.isSuccess)
        assertArrayEquals(compat, File(rootfs, "usr/local/lib/liblinkfix.so").readBytes())
        assertEquals(
            "/usr/local/lib/liblinkfix.so\n",
            File(rootfs, "etc/ld.so.preload").readText(),
        )
    }

    @Test
    fun `ensurePrepared ignores an uninstalled distro`() = runBlocking {
        val result = repo.ensurePrepared(DistroCatalog.debian)
        assertTrue(result.isSuccess)
        assertFalse(repo.rootfsDir(DistroCatalog.debian).exists())
    }
}
