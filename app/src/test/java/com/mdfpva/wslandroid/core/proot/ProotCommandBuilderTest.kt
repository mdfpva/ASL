package com.mdfpva.wslandroid.core.proot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProotCommandBuilderTest {

    private val filesDir: File = Files.createTempDirectory("wslandroid-files").toFile()
    private val nativeDir: File = Files.createTempDirectory("wslandroid-native").toFile()
    private val rootfs = File(filesDir, "distros/alpine")
    private val builder = ProotCommandBuilder(filesDir, nativeDir)

    @Test
    fun `comando interativo usa PRoot embutido e shell sh`() {
        val cmd = builder.buildInteractiveCommand(rootfs)

        assertEquals(File(nativeDir, "libproot.so").absolutePath, cmd.first())
        assertTrue(cmd.containsAll(listOf("-r", rootfs.absolutePath)))
        assertTrue(cmd.containsAll(listOf("-b", "/dev")))
        assertTrue(cmd.containsAll(listOf("-b", "/proc")))
        assertTrue(cmd.containsAll(listOf("-b", "/sys")))
        assertTrue(cmd.containsAll(listOf("-w", "/root")))
        assertTrue(cmd.contains("-0"))
        assertEquals(listOf("/bin/sh", "-l"), cmd.takeLast(2))
    }

    @Test
    fun `monta armazenamento android em mnt android_storage`() {
        val cmd = builder.buildInteractiveCommand(rootfs)
        val storage = File(filesDir, "android_storage")
        val mount = "${storage.absolutePath}:/mnt/android_storage"
        val index = cmd.indexOf(mount)
        assertTrue("bind mount em falta: $cmd", index > 0)
        assertEquals("-b", cmd[index - 1])
        assertTrue(storage.isDirectory)
    }

    @Test
    fun `bind mount usa pasta externa personalizada`() {
        val storage = File(filesDir, "external_files")
        val custom = ProotCommandBuilder(filesDir, nativeDir, storage)
        val cmd = custom.buildCommand(rootfs, "ls -la /mnt/android_storage")
        val mount = "${storage.absolutePath}:/mnt/android_storage"
        val index = cmd.indexOf(mount)
        assertTrue(index > 0)
        assertEquals("-b", cmd[index - 1])
        assertTrue(storage.isDirectory)
    }

    @Test
    fun `comando nao interativo usa sh menos c`() {
        val cmd = builder.buildCommand(rootfs, "cat /etc/alpine-release")
        assertEquals(listOf("/bin/sh", "-c", "cat /etc/alpine-release"), cmd.takeLast(3))
    }

    @Test
    fun `ambiente limpo tem as variaveis necessarias`() {
        val env = builder.buildEnvironment()

        assertEquals("/root", env["HOME"])
        assertEquals("/bin/sh", env["SHELL"])
        assertEquals("root", env["USER"])
        assertEquals(File(nativeDir, "libproot_loader.so").absolutePath, env["PROOT_LOADER"])
        assertEquals(nativeDir.absolutePath, env["LD_LIBRARY_PATH"])
        assertEquals(File(filesDir, "tmp").absolutePath, env["PROOT_TMP_DIR"])
        assertTrue(File(filesDir, "tmp").isDirectory)
        assertTrue(env["PATH"]!!.contains("/bin"))
        assertTrue(!env["PATH"]!!.contains("termux"))
    }

    @Test
    fun `comando interativo prefere bash quando existe no rootfs`() {
        val ubuntu = File(filesDir, "distros/ubuntu")
        File(ubuntu, "bin").mkdirs()
        File(ubuntu, "bin/bash").writeText("")
        val cmd = builder.buildInteractiveCommand(ubuntu)
        assertEquals(listOf("/bin/bash", "-l"), cmd.takeLast(2))
        assertEquals("/bin/bash", builder.interactiveShell(ubuntu))
        val env = builder.interactiveEnvironment(ubuntu)
        assertEquals("/bin/bash", env["SHELL"])
        assertEquals("/root/.bash_history", env["HISTFILE"])
        assertEquals("history -a", env["PROMPT_COMMAND"])
    }

    @Test
    fun `comando interativo usa sh quando nao ha bash`() {
        val alpine = File(filesDir, "distros/alpine")
        File(alpine, "bin").mkdirs()
        File(alpine, "bin/busybox").writeText("")
        assertEquals(listOf("/bin/sh", "-l"), builder.buildInteractiveCommand(alpine).takeLast(2))
        assertEquals("/bin/sh", builder.interactiveShell(alpine))
        val env = builder.interactiveEnvironment(alpine)
        assertEquals("/bin/sh", env["SHELL"])
        assertEquals("/root/.bash_history", env["HISTFILE"])
    }
}
