package com.mdfpva.asl.core.proot

import java.io.File
import java.nio.file.Files

/**
 * Builds command lines and the environment used to invoke bundled PRoot.
 *
 * Expected layout in `nativeLibraryDir` (extracted from the APK via jniLibs):
 *   libproot.so, libtalloc.so, libandroid-shmem.so, libproot_loader.so
 */
class ProotCommandBuilder(
    private val filesDir: File,
    private val nativeLibraryDir: File,
    private val androidStorageDir: File = File(filesDir, "android_storage"),
    private val additionalBinds: (String) -> List<Pair<String, String>> = { emptyList() },
    private val androidStorageDirectory: (instanceId: String) -> File = { androidStorageDir },
    private val sharedDirectory: File = File(filesDir, "shared"),
) {
    val prootBinary: File get() = File(nativeLibraryDir, PROOT_LIBRARY)
    val loaderBinary: File get() = File(nativeLibraryDir, LOADER_LIBRARY)
    private val tmpDir: File get() = File(filesDir, "tmp")

    /** Working directory for the host (Android) process. */
    fun hostWorkingDir(): File = filesDir

    /**
     * Shell to use in interactive mode: `/bin/bash` if it exists in the rootfs
     * (Ubuntu/Debian, with history and line editing); otherwise `/bin/sh`
     * (Alpine/BusyBox, whose `sh` already supports line editing).
     */
    fun interactiveShell(rootfsDir: File): String =
        if (entryExists(rootfsDir, "bin/bash") || entryExists(rootfsDir, "usr/bin/bash")) {
            BASH_SHELL
        } else {
            DEFAULT_SHELL
        }

    /**
     * Additional environment variables for the interactive session. For bash,
     * enable the history file and save each command after the prompt
     * (`history -a`) so history survives unexpected app shutdowns.
     */
    fun interactiveEnvironment(rootfsDir: File): Map<String, String> {
        val shell = interactiveShell(rootfsDir)
        return buildMap {
            put("SHELL", shell)
            put("HISTFILE", "/root/.bash_history")
            put("HISTSIZE", "10000")
            put("HISTFILESIZE", "10000")
            if (shell == BASH_SHELL) put("PROMPT_COMMAND", "history -a")

            // Minimal Debian/Ubuntu images lack dialog, whiptail and often Perl
            // Term::ReadLine. Teletype still asks questions on the interactive PTY.
            if (entryExists(rootfsDir, "usr/share/perl5/Debconf/FrontEnd/Teletype.pm") &&
                GUEST_PATH.split(':').none { dir ->
                    val bin = dir.removePrefix("/")
                    entryExists(rootfsDir, "$bin/dialog") || entryExists(rootfsDir, "$bin/whiptail")
                }
            ) {
                put("DEBIAN_FRONTEND", "teletype")
            }
        }
    }

    /** Interactive login shell inside the rootfs, attached to the PTY. */
    fun buildInteractiveCommand(
        rootfsDir: File,
        workDir: String = DEFAULT_WORK_DIR,
    ): List<String> = baseArguments(rootfsDir, workDir) +
        listOf(interactiveShell(rootfsDir), "-l")

    /** True if the entry exists in the rootfs, even if it is a dangling symlink. */
    private fun entryExists(rootfsDir: File, relativePath: String): Boolean {
        val path = File(rootfsDir, relativePath).toPath()
        return Files.isRegularFile(path) || Files.isSymbolicLink(path)
    }

    /** Non-interactive command: `sh -c "<shellCommand>"`. */
    fun buildCommand(
        rootfsDir: File,
        shellCommand: String,
        workDir: String = DEFAULT_WORK_DIR,
    ): List<String> = baseArguments(rootfsDir, workDir) + listOf(DEFAULT_SHELL, "-c", shellCommand)

    /**
     * Base PRoot bind mounts. Android storage selection is instance-specific;
     * `/shared` always points to the common ASL shared directory. Guest paths
     * are prepared by `RootfsExtractor.prepareRootfs`.
     */
    fun baseArguments(rootfsDir: File, workDir: String = DEFAULT_WORK_DIR): List<String> {
        val storageDirectory = androidStorageDirectory(rootfsDir.name)
        if (!storageDirectory.exists()) storageDirectory.mkdirs()
        if (!sharedDirectory.exists()) sharedDirectory.mkdirs()
        val args = mutableListOf(
            prootBinary.absolutePath,
            "-r", rootfsDir.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${storageDirectory.absolutePath}:$GUEST_STORAGE_DIR",
            "-b", "${storageDirectory.absolutePath}:/storage",
            "-b", "${sharedDirectory.absolutePath}:$GUEST_SHARED_DIR",
            "-w", workDir,
            "-0",
        )
        additionalBinds(rootfsDir.name)
            .filter { File(it.first).isDirectory && it.second.startsWith("/") }
            .forEach { (host, guest) ->
                args.addAll(listOf("-b", "$host:$guest"))
            }
        return args
    }

    /**
     * Clean environment for PRoot. The inherited Android app environment
     * (Termux PATH, LD_PRELOAD, etc.) is intentionally discarded.
     */
    fun buildEnvironment(extra: Map<String, String> = emptyMap()): Map<String, String> {
        tmpDir.mkdirs()
        val env = linkedMapOf(
            "HOME" to "/root",
            "USER" to "root",
            "SHELL" to DEFAULT_SHELL,
            "TERM" to "xterm-256color",
            "PATH" to GUEST_PATH,
            "PROOT_TMP_DIR" to tmpDir.absolutePath,
            "PROOT_LOADER" to loaderBinary.absolutePath,
            "LD_LIBRARY_PATH" to nativeLibraryDir.absolutePath,
        )
        env.putAll(extra)
        return env
    }

    companion object {
        const val PROOT_LIBRARY = "libproot.so"
        const val LOADER_LIBRARY = "libproot_loader.so"
        const val DEFAULT_SHELL = "/bin/sh"
        const val BASH_SHELL = "/bin/bash"
        const val DEFAULT_WORK_DIR = "/root"
        const val GUEST_STORAGE_DIR = "/mnt/android_storage"
        const val GUEST_SHARED_DIR = "/shared"
        const val GUEST_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    }
}
