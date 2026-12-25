package com.mdfpva.wslandroid.core.proot

import java.io.File
import java.nio.file.Files

/**
 * Constrói as linhas de comando e o ambiente para invocar o PRoot embutido.
 *
 * Layout esperado em `nativeLibraryDir` (extraído do APK via jniLibs):
 *   libproot.so, libtalloc.so, libandroid-shmem.so, libproot_loader.so
 */
class ProotCommandBuilder(
    private val filesDir: File,
    private val nativeLibraryDir: File,
    private val androidStorageDir: File = File(filesDir, "android_storage"),
) {
    val prootBinary: File get() = File(nativeLibraryDir, PROOT_LIBRARY)
    val loaderBinary: File get() = File(nativeLibraryDir, LOADER_LIBRARY)
    private val tmpDir: File get() = File(filesDir, "tmp")

    /** Diretório de trabalho do processo anfitrião (Android). */
    fun hostWorkingDir(): File = filesDir

    /**
     * Shell a usar no modo interativo: `/bin/bash` se existir no rootfs
     * (Ubuntu/Debian, com histórico e edição de linha), caso contrário
     * `/bin/sh` (Alpine/BusyBox, cujo `sh` já tem edição de linha).
     */
    fun interactiveShell(rootfsDir: File): String =
        if (entryExists(rootfsDir, "bin/bash") || entryExists(rootfsDir, "usr/bin/bash")) {
            BASH_SHELL
        } else {
            DEFAULT_SHELL
        }

    /**
     * Variáveis de ambiente extra para a sessão interativa. No bash, ativa o
     * ficheiro de histórico e grava cada comando logo após o prompt
     * (`history -a`), para o histórico sobreviver a fechos inesperados da app.
     */
    fun interactiveEnvironment(rootfsDir: File): Map<String, String> {
        val shell = interactiveShell(rootfsDir)
        return if (shell == BASH_SHELL) {
            mapOf(
                "SHELL" to shell,
                "HISTFILE" to "/root/.bash_history",
                "HISTSIZE" to "10000",
                "HISTFILESIZE" to "10000",
                "PROMPT_COMMAND" to "history -a",
            )
        } else {
            // BusyBox ash grava o histórico em ~/.bash_history ao sair, para
            // manter o mesmo ficheiro em todas as distros.
            mapOf(
                "SHELL" to shell,
                "HISTFILE" to "/root/.bash_history",
                "HISTSIZE" to "10000",
                "HISTFILESIZE" to "10000",
            )
        }
    }

    /** Shell interativo (login shell) dentro do rootfs, ligado ao PTY. */
    fun buildInteractiveCommand(
        rootfsDir: File,
        workDir: String = DEFAULT_WORK_DIR,
    ): List<String> = baseArguments(rootfsDir, workDir) +
        listOf(interactiveShell(rootfsDir), "-l")

    /** True se a entrada existir no rootfs, mesmo sendo um symlink pendente. */
    private fun entryExists(rootfsDir: File, relativePath: String): Boolean {
        val path = File(rootfsDir, relativePath).toPath()
        return Files.isRegularFile(path) || Files.isSymbolicLink(path)
    }

    /** Comando não interativo: `sh -c "<shellCommand>"`. */
    fun buildCommand(
        rootfsDir: File,
        shellCommand: String,
        workDir: String = DEFAULT_WORK_DIR,
    ): List<String> = baseArguments(rootfsDir, workDir) + listOf(DEFAULT_SHELL, "-c", shellCommand)

    /**
     * Bind mounts base do PRoot. `/mnt/android_storage` aponta para a pasta
     * externa privada da app (criada se ainda não existir); o destino dentro
     * do rootfs é criado por `RootfsExtractor.prepareRootfs`.
     */
    fun baseArguments(rootfsDir: File, workDir: String = DEFAULT_WORK_DIR): List<String> {
        androidStorageDir.mkdirs()
        return listOf(
            prootBinary.absolutePath,
            "-r", rootfsDir.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${androidStorageDir.absolutePath}:$GUEST_STORAGE_DIR",
            "-w", workDir,
            "-0",
        )
    }

    /**
     * Ambiente limpo para o PRoot. O ambiente herdado da app Android (PATH do
     * Termux, LD_PRELOAD, etc.) é deliberadamente descartado.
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
        const val GUEST_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    }
}
