package com.mdfpva.wslandroid.data.repository

import com.mdfpva.wslandroid.domain.model.DistroCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileDistroRepositoryTest {

    private val baseDir: File = Files.createTempDirectory("wslandroid-repo").toFile()
    private val repo = FileDistroRepository(baseDir)
    private val alpine = DistroCatalog.alpine
    private val rootfs = repo.rootfsDir(alpine)

    private fun createInstalledTree(version: String = alpine.version) {
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/busybox").writeText("busybox")
        // Symlink absoluto como no tar do Alpine: não resolve no host.
        Files.createSymbolicLink(File(rootfs, "bin/sh").toPath(), File("/bin/busybox").toPath())
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/alpine-release").writeText("$version\n")
        File(baseDir, "meta").mkdirs()
        File(baseDir, "meta/${alpine.id}.version").writeText(version)
    }

    @Test
    fun `nao instalado quando nao existe marcador`() {
        assertFalse(repo.isInstalled(alpine))
    }

    @Test
    fun `instalado com marcador e busybox mesmo com symlink sh pendente`() {
        createInstalledTree()
        // Confirma que o symlink /bin/sh não resolve no host (regressão do bug).
        assertFalse(File(rootfs, "bin/sh").exists())
        assertTrue(repo.isInstalled(alpine))
    }

    @Test
    fun `nao instalado se versao no marcador for diferente`() {
        createInstalledTree(version = "3.24.0")
        assertFalse(repo.isInstalled(alpine))
    }

    @Test
    fun `nao instalado sem busybox`() {
        createInstalledTree()
        File(rootfs, "bin/busybox").delete()
        assertFalse(repo.isInstalled(alpine))
    }
}
