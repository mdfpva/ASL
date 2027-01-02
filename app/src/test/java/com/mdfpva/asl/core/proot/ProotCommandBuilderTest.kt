package com.mdfpva.asl.core.proot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProotCommandBuilderTest {

    private val filesDir: File = Files.createTempDirectory("asl-files").toFile()
    private val nativeDir: File = Files.createTempDirectory("asl-native").toFile()
    private val rootfs = File(filesDir, "distros/alpine")
    private val builder = ProotCommandBuilder(filesDir, nativeDir)

    @Test
    fun `interactive command uses bundled PRoot and sh shell`() {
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
    fun `mounts Android storage at mnt android_storage`() {
        val cmd = builder.buildInteractiveCommand(rootfs)
        val storage = File(filesDir, "android_storage")
        val mount = "${storage.absolutePath}:/mnt/android_storage"
        val index = cmd.indexOf(mount)
        assertTrue("Missing bind mount: $cmd", index > 0)
        assertEquals("-b", cmd[index - 1])
        assertTrue(cmd.contains("${storage.absolutePath}:/storage"))
        assertTrue(storage.isDirectory)
    }

    @Test
    fun `bind mount uses a custom external directory`() {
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
    fun `adds configured persistent user bind mounts`() {
        val host = File(filesDir, "phone-share").apply { mkdirs() }
        val configured = ProotCommandBuilder(
            filesDir,
            nativeDir,
            additionalBinds = { distroId ->
                if (distroId == "alpine") listOf(host.absolutePath to "/mnt/project") else emptyList()
            },
        )
        val cmd = configured.buildInteractiveCommand(rootfs)
        val mount = "${host.absolutePath}:/mnt/project"
        val index = cmd.indexOf(mount)
        assertTrue("Missing user bind mount: $cmd", index > 0)
        assertEquals("-b", cmd[index - 1])
        assertTrue(!configured.buildInteractiveCommand(File(filesDir, "distros/debian")).contains(mount))
    }

    @Test
    fun `uses the selected Android storage directory for every new PRoot command`() {
        val privateStorage = File(filesDir, "private-storage").apply { mkdirs() }
        val sharedStorage = File(filesDir, "shared-storage").apply { mkdirs() }
        var selected = privateStorage
        val configured = ProotCommandBuilder(
            filesDir,
            nativeDir,
            androidStorageDirectory = { selected },
        )

        assertTrue(configured.baseArguments(rootfs).contains("${privateStorage.absolutePath}:/mnt/android_storage"))
        selected = sharedStorage
        assertTrue(configured.baseArguments(rootfs).contains("${sharedStorage.absolutePath}:/mnt/android_storage"))
    }

    @Test
    fun `selects Android storage independently for each rootfs instance`() {
        val alpineA = File(filesDir, "distros/alpine-a")
        val alpineB = File(filesDir, "distros/alpine-b")
        val publicStorage = File(filesDir, "shared")
        val privateStorage = File(filesDir, "private/alpine-b")
        val configured = ProotCommandBuilder(
            filesDir,
            nativeDir,
            androidStorageDirectory = { instanceId ->
                if (instanceId == "alpine-a") publicStorage else privateStorage
            },
        )

        assertTrue(configured.baseArguments(alpineA).contains("${publicStorage.absolutePath}:/mnt/android_storage"))
        assertTrue(configured.baseArguments(alpineA).contains("${publicStorage.absolutePath}:/storage"))
        assertTrue(configured.baseArguments(alpineB).contains("${privateStorage.absolutePath}:/mnt/android_storage"))
        assertTrue(configured.baseArguments(alpineB).contains("${privateStorage.absolutePath}:/storage"))
    }

    @Test
    fun `binds one always shared directory for every distro instance`() {
        val alpineA = File(filesDir, "distros/alpine-a")
        val debian = File(filesDir, "distros/debian-1")
        val commandA = builder.baseArguments(alpineA)
        val commandDebian = builder.baseArguments(debian)
        val sharedDirectory = File(filesDir, "shared")

        assertTrue(commandA.contains("${sharedDirectory.absolutePath}:/shared"))
        assertTrue(commandDebian.contains("${sharedDirectory.absolutePath}:/shared"))
        assertTrue(sharedDirectory.isDirectory)
    }

    @Test
    fun `non-interactive command uses sh with c option`() {
        val cmd = builder.buildCommand(rootfs, "cat /etc/alpine-release")
        assertEquals(listOf("/bin/sh", "-c", "cat /etc/alpine-release"), cmd.takeLast(3))
    }

    @Test
    fun `clean environment has the required variables`() {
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
    fun `minimal debconf images use interactive teletype only for login shells`() {
        for (name in listOf("ubuntu", "debian", "other-version")) {
            val root = File(filesDir, "distros/$name")
            val module = File(root, "usr/share/perl5/Debconf/FrontEnd/Teletype.pm")
            module.parentFile!!.mkdirs()
            module.writeText("")
            if (name != "other-version") {
                File(root, "usr/bin").mkdirs()
                File(root, "usr/bin/bash").writeText("")
            }
            val env = builder.buildEnvironment(builder.interactiveEnvironment(root))
            assertEquals("teletype", env["DEBIAN_FRONTEND"])
            assertTrue("DEBCONF_NOWARNINGS" !in env)
        }
        assertTrue("DEBIAN_FRONTEND" !in builder.buildEnvironment())
        assertTrue("DEBIAN_FRONTEND" !in builder.interactiveEnvironment(rootfs))
    }

    @Test
    fun `new sessions respect dialog tools installed after rootfs extraction`() {
        val root = File(filesDir, "distros/ubuntu")
        val module = File(root, "usr/share/perl5/Debconf/FrontEnd/Teletype.pm")
        module.parentFile!!.mkdirs()
        module.writeText("")
        for (path in listOf("usr/bin/whiptail", "usr/bin/dialog", "usr/local/bin/dialog", "bin/whiptail")) {
            assertEquals("teletype", builder.interactiveEnvironment(root)["DEBIAN_FRONTEND"])
            val tool = File(root, path)
            tool.parentFile!!.mkdirs()
            tool.writeText("")
            assertTrue("DEBIAN_FRONTEND" !in builder.interactiveEnvironment(root))
            assertTrue(tool.delete())
        }
    }

    @Test
    fun `interactive command prefers bash when it exists in the rootfs`() {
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
    fun `interactive command uses sh when bash is unavailable`() {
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
