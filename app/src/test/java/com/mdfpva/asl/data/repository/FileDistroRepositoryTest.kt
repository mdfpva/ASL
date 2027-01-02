package com.mdfpva.asl.data.repository

import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.domain.model.InstallState
import com.mdfpva.asl.core.rootfs.deleteTree
import com.mdfpva.asl.core.rootfs.Sha256
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream

class FileDistroRepositoryTest {

    private val baseDir: File = Files.createTempDirectory("asl-repo").toFile()
    private val repo = FileDistroRepository(baseDir)

    @Test
    fun `transfer aborts on failed listings or nested links`() {
        val missing = File(baseDir, "missing")
        assertTrue(runCatching { transferChildren(missing) }.isFailure)
        assertTrue(transferChildren(baseDir).isEmpty())
        Files.createSymbolicLink(File(baseDir, "link").toPath(), missing.toPath())
        assertTrue(runCatching { transferChildren(baseDir) }.isFailure)
    }

    @Test
    fun `verified cache is hashed once and stale staging is replaced safely`() = runBlocking {
        val distro = DistroCatalog.alpine
        val archive = rootfsArchiveFile(File(baseDir, "downloads"), distro)
        val staging = File(baseDir, "downloads/alpine.installing").apply { mkdirs() }
        val keep = File(baseDir, "keep").apply { mkdir() }
        Files.createSymbolicLink(File(staging, "link").toPath(), keep.toPath())
        TarArchiveOutputStream(GZIPOutputStream(archive.outputStream())).use { tar ->
            for (name in listOf("bin/sh", "etc/os-release")) {
                tar.putArchiveEntry(TarArchiveEntry(name))
                tar.closeArchiveEntry()
            }
        }
        var hashes = 0
        val repository = FileDistroRepository(baseDir, sha256 = { hashes++; Sha256.ofFile(it) })
        val states = repository.install(distro.copy(sha256 = Sha256.ofFile(archive))).toList()
        assertEquals(InstallState.Ready, states.last())
        assertEquals(1, hashes)
        assertTrue(keep.exists())
        assertTrue(repository.isInstalled(distro))
        assertFalse(staging.exists())
        assertFalse(archive.exists())
    }

    @Test
    fun `optional offline catalog archives install and uninstall in isolation`() = runBlocking {
        val cache = System.getenv("ASL_TEST_ARCHIVES")
        org.junit.Assume.assumeTrue(!cache.isNullOrBlank())
        try {
            DistroCatalog.all.forEach { distro ->
                val source = File(cache, distro.archiveFileName)
                assertEquals(distro.sha256, Sha256.ofFile(source))
                File(baseDir, "downloads").mkdirs()
                source.copyTo(rootfsArchiveFile(File(baseDir, "downloads"), distro))
                assertEquals(InstallState.Ready, repo.install(distro).toList().last())
                assertTrue(repo.isInstalled(distro))
                repo.ensurePrepared(distro).getOrThrow()
                repo.uninstall(distro).getOrThrow()
                assertFalse(repo.isInstalled(distro))
            }
        } finally {
            deleteTree(baseDir.toPath())
        }
    }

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
    fun `legacy catalog installations are registered in place`() {
        val originalRoot = createInstalledTree(DistroCatalog.alpine)
        val instances = repo.instances()

        assertEquals(
            listOf(
                com.mdfpva.asl.domain.model.DistroInstance(
                    id = DistroCatalog.alpine.id,
                    definitionId = DistroCatalog.alpine.id,
                    name = DistroCatalog.alpine.displayName,
                    installed = true,
                ),
            ),
            instances,
        )
        assertEquals(originalRoot, repo.rootfsDir(DistroCatalog.alpine))
        assertTrue(File(baseDir, "meta/alpine.instance").isFile)
        assertEquals(instances, FileDistroRepository(baseDir).instances())
    }

    @Test
    fun `named instances of the same distro persist with independent stable IDs`() {
        val first = repo.createInstance(DistroCatalog.alpine.id, "Python lab").getOrThrow()
        val second = repo.createInstance(DistroCatalog.alpine.id, "Web server").getOrThrow()

        assertTrue(first.id != second.id)
        assertTrue(first.id.startsWith("alpine-"))
        assertFalse(first.installed)
        assertEquals(
            listOf(first, second).sortedBy { it.name },
            FileDistroRepository(baseDir).instances(),
        )
        val runtimeDistro = repo.distroForInstance(first.id)!!
        assertEquals(first.id, runtimeDistro.id)
        assertEquals(DistroCatalog.alpine.id, runtimeDistro.definitionId)
        assertEquals("Python lab", runtimeDistro.displayName)
        assertEquals("apk update", packageIndexRefreshCommand(runtimeDistro.definitionId))
        assertTrue(repo.createInstance(DistroCatalog.alpine.id, "python LAB").isFailure)
    }

    @Test
    fun `repository installs two named instances into isolated rootfs directories`() = runBlocking {
        val first = repo.createInstance(DistroCatalog.alpine.id, "Python lab").getOrThrow()
        val second = repo.createInstance(DistroCatalog.alpine.id, "Web server").getOrThrow()

        val distros = listOf(first, second).map { instance ->
            repo.distroForInstance(instance.id)!!.also { distro ->
                val archive = rootfsArchiveFile(File(baseDir, "downloads"), distro)
                archive.parentFile?.mkdirs()
                writeMinimalAlpineArchive(archive)
            }
        }
        coroutineScope {
            distros.map { distro ->
                async {
                    val archive = rootfsArchiveFile(File(baseDir, "downloads"), distro)
                    assertEquals(
                        InstallState.Ready,
                        repo.install(distro.copy(sha256 = Sha256.ofFile(archive))).toList().last(),
                    )
                }
            }.forEach { it.await() }
        }

        val firstDistro = repo.distroForInstance(first.id)!!
        val secondDistro = repo.distroForInstance(second.id)!!
        assertTrue(repo.isInstalled(firstDistro))
        assertTrue(repo.isInstalled(secondDistro))
        assertFalse(repo.rootfsDir(firstDistro) == repo.rootfsDir(secondDistro))
        File(repo.rootfsDir(firstDistro), "instance-only").writeText("first")
        assertFalse(File(repo.rootfsDir(secondDistro), "instance-only").exists())
        assertEquals(setOf(first.id, second.id), repo.installedIds())
        assertTrue(repo.deleteInstance(first.id).isFailure)
        repo.uninstall(firstDistro).getOrThrow()
        repo.deleteInstance(first.id).getOrThrow()
        assertFalse(repo.isInstalled(firstDistro))
        assertTrue(repo.isInstalled(secondDistro))
        assertEquals(listOf(second.id), repo.instances().map { it.id })
    }

    @Test
    fun `renaming an instance changes metadata but not its ID or rootfs`() {
        val legacyRoot = createInstalledTree(DistroCatalog.debian)
        val original = repo.instances().single()

        val renamed = repo.renameInstance(original.id, "Debian build box").getOrThrow()

        assertEquals(original.id, renamed.id)
        assertEquals("Debian build box", renamed.name)
        assertTrue(renamed.installed)
        assertEquals(legacyRoot, repo.rootfsDir(DistroCatalog.debian))
        assertEquals(renamed, FileDistroRepository(baseDir).instances().single())
    }

    @Test
    fun `instance names and distro definitions are validated`() {
        assertTrue(repo.createInstance("unknown", "Unknown").isFailure)
        assertTrue(repo.createInstance(DistroCatalog.alpine.id, "  ").isFailure)
        assertTrue(
            repo.createInstance(
                DistroCatalog.alpine.id,
                "x".repeat(49),
            ).isFailure,
        )
        assertTrue(
            repo.createInstance(
                DistroCatalog.alpine.id,
                "line\u0000break",
            ).isFailure,
        )
    }

    @Test
    fun `installed with marker and shell even with a dangling symlink`() {
        val rootfs = createInstalledTree()
        // Confirm that the /bin/sh symlink does not resolve on the host (regression test).
        assertFalse(File(rootfs, "bin/sh").exists())
        assertTrue(repo.isInstalled(DistroCatalog.alpine))
    }

    @Test
    fun `catalog updates preserve installed versions and user files`() = runBlocking {
        val root = createInstalledTree(version = "3.24.0")
        val data = File(root, "notes").apply { writeText("keep") }
        assertTrue(repo.isInstalled(DistroCatalog.alpine))
        assertEquals(listOf(InstallState.Ready), repo.install(DistroCatalog.alpine).toList())
        assertEquals("keep", data.readText())
        assertEquals("3.24.0", File(baseDir, "meta/alpine.version").readText())
    }

    @Test
    fun `uninstall removes directory links without deleting their contents`() = runBlocking {
        val root = createInstalledTree()
        val other = createInstalledTree(DistroCatalog.debian)
        Files.createSymbolicLink(File(root, "linked").toPath(), other.toPath())
        repo.uninstall(DistroCatalog.alpine).getOrThrow()
        assertFalse(root.exists())
        assertTrue(repo.isInstalled(DistroCatalog.debian))
        assertEquals(setOf("debian"), repo.installedIds())
    }

    @Test
    fun `failed uninstall keeps marker and reports failure`() = runBlocking {
        createInstalledTree()
        val marker = File(baseDir, "meta/alpine.version")
        marker.delete()
        marker.mkdir()
        File(marker, "unexpected").writeText("keep")
        assertTrue(repo.uninstall(DistroCatalog.alpine).isFailure)
        assertTrue(marker.exists())
    }

    @Test
    fun `install refuses an unmarked existing tree before downloading`() = runBlocking {
        val root = createInstalledTree()
        File(baseDir, "meta/alpine.version").delete()
        val distro = DistroCatalog.alpine.copy(downloadUrl = "invalid")
        val state = repo.install(distro).toList().single()
        assertTrue(state is InstallState.Error && state.existingFiles && state.message.contains("existing"))
        assertTrue(File(root, "bin/busybox").exists())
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

    private fun writeMinimalAlpineArchive(archive: File) {
        TarArchiveOutputStream(GZIPOutputStream(archive.outputStream())).use { tar ->
            for (name in listOf("bin/sh", "etc/os-release")) {
                tar.putArchiveEntry(TarArchiveEntry(name))
                tar.closeArchiveEntry()
            }
        }
    }
}
