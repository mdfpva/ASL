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
}
