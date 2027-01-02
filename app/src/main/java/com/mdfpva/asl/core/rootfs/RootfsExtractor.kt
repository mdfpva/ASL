package com.mdfpva.asl.core.rootfs

import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * Extracts an Alpine/Ubuntu/Debian `.tar.gz` or `.tar.xz` rootfs into an app
 * directory.
 *
 * - Validates all paths (no `..`, absolute paths, or writes through extracted
 *   symlinks).
 * - Recreates symlinks (preserves absolute links such as
 *   `/bin/sh -> /bin/busybox`, which resolve inside the rootfs).
 * - Preserves POSIX permissions (including executable bits for BusyBox).
 * - Emits progress (0..1) based on compressed bytes read.
 */
class RootfsExtractor(
    /**
     * Compatibility library (LD_PRELOAD via `/etc/ld.so.preload`) for glibc
     * distros. Android rejects hard links in app data (EACCES), which breaks
     * `dpkg`/`apt` (`/var/lib/dpkg/status-old`) and tools such as `ln`/`git`.
     * The library replaces `link()` with a copy when the kernel rejects it.
     * It is loaded only inside glibc rootfs files (never Alpine/musl).
     */
    private val compatLibrary: (() -> ByteArray)? = null,
    /**
     * Compatibility shim for Alpine's apk-tools 3.x under PRoot. The library
     * disables O_TMPFILE/linkat("/proc/self/fd/...") and memfd_create so apk
     * uses its regular-file fallback when /proc is bind-mounted. Installed only
     * inside Alpine rootfs files (musl).
     */
    private val apkCompatLibrary: (() -> ByteArray)? = null,
) {

    fun extract(archive: File, targetDir: File): Flow<Float?> = flow {
        if (!targetDir.mkdirs()) {
            throw IOException("Extraction requires a new directory: ${targetDir.absolutePath}")
        }
        val root = targetDir.canonicalFile
        val archiveLength = archive.length().coerceAtLeast(1L)
        // Some rootfs archives (e.g. Debian from proot-distro) contain a single
        // top-level directory ("debian-trixie-aarch64/..."). Strip that prefix
        // so the rootfs contents end up at the root of `targetDir`.
        val stripPrefix = detectSingleRootDir(archive)
        val counting = CountingInputStream(FileInputStream(archive))
        RootfsCompression.open(counting).use { decompressed ->
            TarArchiveInputStream(decompressed).use { tar ->
                var lastPercent = -1
                emit(null)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = tar.nextEntry ?: break
                    val percent = ((counting.count.toFloat() / archiveLength.toFloat()) * 100f)
                        .toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        emit(percent / 100f)
                        lastPercent = percent
                    }
                    val fullName = RootfsPaths.sanitizeEntryName(entry.name) ?: continue
                    val relative = if (stripPrefix != null) {
                        if (fullName == stripPrefix) continue
                        if (!fullName.startsWith("$stripPrefix/")) continue
                        fullName.removePrefix("$stripPrefix/")
                    } else {
                        fullName
                    }
                    if (relative.isEmpty()) continue
                    extractEntry(tar, entry, root, relative, stripPrefix)
                }
            }
        }
        emit(1f)
    }.flowOn(Dispatchers.IO)

    /**
     * Detects whether all tar entries are inside a single top-level directory
     * (with an explicit directory entry for it). Returns that directory's name,
     * or null if the rootfs is already at the archive root.
     */
    private suspend fun detectSingleRootDir(archive: File): String? {
        var common: String? = null
        var found = false
        var hasTopDirEntry = false
        var hasNestedEntry = false
        RootfsCompression.open(archive).use { decompressed ->
            TarArchiveInputStream(decompressed).use { tar ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = tar.nextEntry ?: break
                    val name = RootfsPaths.sanitizeEntryName(entry.name) ?: continue
                    val first = name.substringBefore('/')
                    if (!found) {
                        common = first
                        found = true
                    } else if (common != first) {
                        return null
                    }
                    if (name == first && entry.isDirectory) hasTopDirEntry = true
                    if (name.contains('/')) hasNestedEntry = true
                }
            }
        }
        return if (found && hasTopDirEntry && hasNestedEntry) common else null
    }

    /**
     * Creates the minimum structure expected by PRoot and configures DNS/hosts.
     * Call this after [extract] completes successfully.
     */
    fun prepareRootfs(rootfsDir: File, freshInstall: Boolean = false) {
        if (!Files.isDirectory(rootfsDir.toPath(), NOFOLLOW_LINKS)) {
            throw IOException("The distribution root filesystem is unavailable.")
        }
        chmod(rootfsDir, 0b111_101_101)
        listOf("root", "tmp", "dev", "dev/shm", "proc", "sys", "mnt/android_storage", "storage", "shared", "etc")
            .forEach { relative ->
                val dir = File(rootfsDir, relative)
                ensureSafeParentDirs(rootfsDir, "$relative/.")
                chmod(dir, 0b111_101_101)
            }
        // /tmp writable by everyone (sticky, as on a typical Linux system).
        chmod(File(rootfsDir, "tmp"), 0b1_111_111_111)
        // Home shortcuts point at the separate Android storage and common-share binds.
        val storageLink = File(rootfsDir, "root/storage").toPath()
        if (!Files.exists(storageLink) && !Files.isSymbolicLink(storageLink)) {
            try {
                Files.createSymbolicLink(storageLink, java.nio.file.Paths.get("/mnt/android_storage"))
            } catch (_: Exception) {
                // Without the symlink, /mnt/android_storage remains directly accessible.
            }
        }
        val sharedLink = File(rootfsDir, "root/shared").toPath()
        if (!Files.exists(sharedLink) && !Files.isSymbolicLink(sharedLink)) {
            try {
                Files.createSymbolicLink(sharedLink, java.nio.file.Paths.get("/shared"))
            } catch (_: Exception) {
                // Without the symlink, /shared remains directly accessible.
            }
        }
        // Public DNS for the MVP (Android does not expose /etc/resolv.conf to the app).
        fun defaultConfig(name: String, text: String) {
            val file = File(rootfsDir, "etc/$name")
            if (freshInstall || Files.notExists(file.toPath(), NOFOLLOW_LINKS)) {
                writeConfigFile(file, text)
            }
        }
        defaultConfig("resolv.conf", "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        defaultConfig("hosts", "127.0.0.1 localhost\n::1 localhost\n")
        installGlibcCompat(rootfsDir)
        installAlpineCompat(rootfsDir)
    }

    /**
     * Installs ASL's SSH server defaults into a freshly extracted rootfs.
     * This is intentionally separate from [prepareRootfs], which also runs
     * when starting an already-installed distro and must not overwrite edits.
     */
    fun configureSshdDefaults(rootfsDir: File) {
        ensureSafeParentDirs(rootfsDir, "etc/ssh/sshd_config")
        writeConfigFile(
            File(rootfsDir, "etc/ssh/sshd_config"),
            SSHD_CONFIG,
        )
    }

    /**
     * In glibc rootfs files (Ubuntu/Debian), installs the hard-link
     * compatibility library and registers it in `/etc/ld.so.preload`. Without
     * it, `apt`/`dpkg` fail to create backups such as `/var/lib/dpkg/status-old`.
     */
    private fun installGlibcCompat(rootfsDir: File) {
        if (!isGlibcRootfs(rootfsDir)) return
        val bytes = compatLibrary?.invoke() ?: return
        val relative = "usr/local/lib/liblinkfix.so"
        ensureSafeParentDirs(rootfsDir, relative)
        writeManagedFile(File(rootfsDir, relative), bytes, 0b111_101_101)
        val preload = File(rootfsDir, "etc/ld.so.preload")
        val existing = when {
            Files.notExists(preload.toPath(), NOFOLLOW_LINKS) -> ""
            !Files.isRegularFile(preload.toPath(), NOFOLLOW_LINKS) || preload.length() > 64 * 1024 ->
                throw IOException("Cannot safely update /etc/ld.so.preload. Check its type and size.")
            else -> preload.readText()
        }
        if (existing.lineSequence().none { "/$relative" in it.substringBefore('#').split(' ', ':', '\t') }) {
            writeConfigFile(preload, "/$relative\n$existing")
        }
    }

    private fun isGlibcRootfs(rootfsDir: File): Boolean {
        val candidates = listOf(
            "usr/lib/aarch64-linux-gnu/libc.so.6",
            "lib/aarch64-linux-gnu/libc.so.6",
            "usr/lib/ld-linux-aarch64.so.1",
            "lib/ld-linux-aarch64.so.1",
        )
        return candidates.any { relative ->
            val path = File(rootfsDir, relative).toPath()
            Files.isRegularFile(path) || Files.isSymbolicLink(path)
        }
    }

    /**
     * Alpine apk-tools 3.x tries O_TMPFILE + linkat("/proc/self/fd/...") for
     * cache/database writes. PRoot cannot translate that path when /proc is
     * mounted, producing "Permission denied" on update/add/fix/upgrade.
     * Install a musl LD_PRELOAD shim and an apk wrapper that loads it.
     * Runs idempotently from [prepareRootfs] so existing installs are repaired.
     */
    private fun installAlpineCompat(rootfsDir: File) {
        if (!isAlpineRootfs(rootfsDir)) return
        val bytes = apkCompatLibrary?.invoke() ?: return
        val library = File(rootfsDir, APK_COMPAT_LIBRARY_PATH)
        ensureSafeParentDirs(rootfsDir, APK_COMPAT_LIBRARY_PATH)
        writeManagedFile(library, bytes, 0b111_101_101)
        val wrapper = File(rootfsDir, APK_WRAPPER_PATH)
        ensureSafeParentDirs(rootfsDir, APK_WRAPPER_PATH)
        writeManagedFile(wrapper, APK_WRAPPER_SCRIPT.toByteArray(), 0b111_101_101)
    }

    private fun isAlpineRootfs(rootfsDir: File): Boolean {
        val candidates = listOf(
            "etc/alpine-release",
            "sbin/apk",
            "usr/bin/apk",
            "lib/apk/db/installed",
        )
        return candidates.any { relative ->
            val path = File(rootfsDir, relative).toPath()
            Files.isRegularFile(path) || Files.isSymbolicLink(path)
        }
    }

    private fun writeManagedFile(file: File, bytes: ByteArray, mode: Int) {
        val path = file.toPath()
        if (Files.isRegularFile(path, NOFOLLOW_LINKS) && file.length() == bytes.size.toLong() &&
            file.readBytes().contentEquals(bytes)
        ) {
            chmod(file, mode)
            return
        }
        // Never truncate an active preload library or write through a link.
        val temp = File.createTempFile(".asl-", ".tmp", file.parentFile)
        try {
            temp.writeBytes(bytes)
            chmod(temp, mode)
            try {
                Files.move(temp.toPath(), path, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), path, REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    /**
     * Writes a rootfs configuration file. If a symlink exists (e.g.
     * `/etc/resolv.conf -> /run/...` in some distros), remove it to avoid
     * following an absolute path outside the rootfs on the host system.
     */
    private fun writeConfigFile(file: File, content: String) {
        writeManagedFile(file, content.toByteArray(), 0b110_100_100)
    }

    private fun extractEntry(
        tar: TarArchiveInputStream,
        entry: TarArchiveEntry,
        root: File,
        relative: String,
        stripPrefix: String?,
    ) {
        val dest = File(root, relative)
        if (!dest.toPath().normalize().startsWith(root.toPath())) {
            throw IOException("Tar entry outside rootfs: ${entry.name}")
        }
        ensureSafeParentDirs(root, relative)

        when {
            entry.isDirectory -> {
                if (Files.isSymbolicLink(dest.toPath())) throw IOException("Directory conflicts with a link: $relative")
                if (dest.exists() && !dest.isDirectory && !dest.delete()) {
                    throw IOException("Could not replace file with directory: ${dest.absolutePath}")
                }
                if (!dest.exists() && !dest.mkdirs()) {
                    throw IOException("Could not create directory ${dest.absolutePath}")
                }
                chmod(dest, defaultMode(entry.mode, 0b111_101_101))
            }

            entry.isSymbolicLink -> {
                val linkTarget = entry.linkName
                if (linkTarget.isNullOrEmpty()) return
                deleteIfExists(dest)
                dest.parentFile?.mkdirs()
                Files.createSymbolicLink(dest.toPath(), File(linkTarget).toPath())
            }

            entry.isLink -> {
                val rawTarget = RootfsPaths.sanitizeEntryName(entry.linkName) ?: return
                val targetRelative = if (stripPrefix != null && rawTarget.startsWith("$stripPrefix/")) {
                    rawTarget.removePrefix("$stripPrefix/")
                } else {
                    rawTarget
                }
                val existing = File(root, targetRelative)
                ensureSafeParentDirs(root, targetRelative)
                if (Files.exists(existing.toPath(), NOFOLLOW_LINKS)) {
                    deleteIfExists(dest)
                    dest.parentFile?.mkdirs()
                    try {
                        Os.link(existing.absolutePath, dest.absolutePath)
                    } catch (_: Exception) {
                        // On Android (SELinux/f2fs), hard links in app data can
                        // fail with EACCES/EPERM. Copy the contents and preserve
                        // the mode so the rootfs remains functional.
                        copyHardLinkFallback(existing, dest)
                    }
                }
            }

            entry.isFile -> {
                deleteIfExists(dest)
                dest.parentFile?.mkdirs()
                FileOutputStream(dest).use { output -> tar.copyTo(output) }
                chmod(dest, defaultMode(entry.mode, 0b110_100_100))
            }

            // Devices, FIFOs, etc. are unsupported without root; skip them.
            else -> Unit
        }
    }

    /**
     * Ensures no parent directory is a symlink (so a later entry cannot write
     * outside the rootfs through a link created earlier).
     */
    private fun ensureSafeParentDirs(root: File, relativePath: String) {
        val parts = relativePath.split('/')
        var current = root
        for (index in 0 until parts.size - 1) {
            val next = File(current, parts[index])
            if (Files.isSymbolicLink(next.toPath())) {
                throw IOException("Unsafe path in archive (intermediate symlink): $relativePath")
            }
            if (!next.exists()) {
                if (!next.mkdirs() && !next.isDirectory) {
                    throw IOException("Could not create ${next.absolutePath}")
                }
            } else if (!next.isDirectory) {
                throw IOException("Unsafe path in archive (parent is not a directory): $relativePath")
            }
            current = next
        }
    }

    private fun copyHardLinkFallback(existing: File, dest: File) {
        val existingPath = existing.toPath()
        when {
            Files.isSymbolicLink(existingPath) -> {
                Files.createSymbolicLink(dest.toPath(), Files.readSymbolicLink(existingPath))
            }

            existing.isFile -> {
                existing.inputStream().use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                val mode = try {
                    Os.stat(existing.absolutePath).st_mode and 0b111_111_111
                } catch (_: Exception) {
                    0b110_100_100
                }
                chmod(dest, mode)
            }

            else -> throw IOException(
                "Invalid hard link in archive: ${existing.absolutePath} -> ${dest.absolutePath}",
            )
        }
    }

    private fun deleteIfExists(file: File) {
        if (Files.isSymbolicLink(file.toPath()) || file.isFile) {
            if (!file.delete()) throw IOException("Could not remove ${file.absolutePath}")
        } else if (file.isDirectory) {
            throw IOException("Tar entry collides with an existing directory: ${file.absolutePath}")
        }
    }

    private fun defaultMode(mode: Int, fallback: Int): Int {
        val permissions = mode and 0b111_111_111
        return if (permissions == 0) fallback else permissions
    }

    private fun chmod(file: File, mode: Int) {
        try {
            Os.chmod(file.absolutePath, mode)
        } catch (_: Exception) {
            // Permissions are "nice to have"; the app owns these files.
        }
    }

    private class CountingInputStream(input: java.io.InputStream) : FilterInputStream(input) {
        var count: Long = 0L
            private set

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) count++
            return value
        }

        override fun read(b: ByteArray): Int = read(b, 0, b.size)

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = super.read(b, off, len)
            if (read > 0) count += read
            return read
        }
    }

    private companion object {
        const val APK_COMPAT_LIBRARY_PATH = "usr/local/lib/asl/libapkprootfix.so"
        const val APK_WRAPPER_PATH = "usr/local/sbin/apk"

        val APK_WRAPPER_SCRIPT = """
            #!/bin/sh
            # ASL PRoot compatibility wrapper for Alpine apk-tools 3.x.
            case ":${'$'}{LD_PRELOAD:-}:" in
              *:/usr/local/lib/asl/libapkprootfix.so:*) ;;
              *) LD_PRELOAD="/usr/local/lib/asl/libapkprootfix.so${'$'}{LD_PRELOAD:+:${'$'}LD_PRELOAD}" ;;
            esac
            export LD_PRELOAD
            exec /sbin/apk "${'$'}@"
        """.trimIndent() + "\n"

        val SSHD_CONFIG = """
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
        """.trimIndent() + "\n"

        const val BUFFER_SIZE = 64 * 1024
    }
}
