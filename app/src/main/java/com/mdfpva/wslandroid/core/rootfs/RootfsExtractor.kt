package com.mdfpva.wslandroid.core.rootfs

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

/**
 * Extrai um rootfs `.tar.gz` ou `.tar.xz` (Alpine/Ubuntu/Debian) para um
 * diretório da app.
 *
 * - Valida todos os caminhos (sem `..`, sem absolutos, sem escrita através de
 *   symlinks já extraídos).
 * - Recria symlinks com `Os.symlink` (preserva links absolutos como
 *   `/bin/sh -> /bin/busybox`, que passam a resolver dentro do rootfs).
 * - Preserva as permissões POSIX (executável para o BusyBox e afins).
 * - Emite progresso (0..1) baseado nos bytes comprimidos já lidos.
 */
class RootfsExtractor(
    /**
     * Libraria de compatibilidade (LD_PRELOAD via `/etc/ld.so.preload`) para
     * distros glibc. O Android recusa hard links em dados de apps (EACCES), o
     * que parte o `dpkg`/`apt` (`/var/lib/dpkg/status-old`) e ferramentas como
     * `ln`/`git`; a libraria substitui `link()` por uma cópia quando o kernel
     * recusa. É carregada apenas dentro de rootfs glibc (nunca no Alpine/musl).
     */
    private val compatLibrary: (() -> ByteArray)? = null,
) {

    fun extract(archive: File, targetDir: File): Flow<Float?> = flow {
        if (targetDir.exists() && !targetDir.deleteRecursively()) {
            throw IOException("Could not clean ${targetDir.absolutePath}")
        }
        if (!targetDir.mkdirs() && !targetDir.isDirectory) {
            throw IOException("Could not create ${targetDir.absolutePath}")
        }
        val root = targetDir.canonicalFile
        val archiveLength = archive.length().coerceAtLeast(1L)
        // Alguns rootfs (ex.: Debian do proot-distro) vêm dentro de um único
        // diretório de topo ("debian-trixie-aarch64/..."); nesse caso removemos
        // esse prefixo para o rootfs ficar na raiz de `targetDir`.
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
     * Deteta se todas as entradas do tar vivem dentro de um único diretório de
     * topo (com uma entrada de diretório explícita para ele). Devolve o nome
     * desse diretório ou null se o rootfs já estiver na raiz do arquivo.
     */
    private fun detectSingleRootDir(archive: File): String? {
        var common: String? = null
        var found = false
        var hasTopDirEntry = false
        var hasNestedEntry = false
        RootfsCompression.open(archive).use { decompressed ->
            TarArchiveInputStream(decompressed).use { tar ->
                while (true) {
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
     * Cria a estrutura mínima esperada pelo PRoot e configura DNS/hosts.
     * Deve ser chamado depois de [extract] ter terminado com sucesso.
     */
    fun prepareRootfs(rootfsDir: File) {
        chmod(rootfsDir, 0b111_101_101)
        listOf("root", "tmp", "dev", "dev/shm", "proc", "sys", "mnt/android_storage", "etc")
            .forEach { relative ->
                val dir = File(rootfsDir, relative)
                if (!dir.exists() || !dir.isDirectory) {
                    deleteIfExistsOrEmpty(dir)
                    dir.mkdirs()
                }
                chmod(dir, 0b111_101_101)
            }
        // /tmp escrevível por todos (sticky, como num Linux normal).
        chmod(File(rootfsDir, "tmp"), 0b1_111_111_111)
        // Atalho ~/storage -> /mnt/android_storage (bind mount feito pelo PRoot).
        val storageLink = File(rootfsDir, "root/storage").toPath()
        if (!Files.exists(storageLink) && !Files.isSymbolicLink(storageLink)) {
            try {
                Os.symlink("/mnt/android_storage", storageLink.toString())
            } catch (_: Exception) {
                // Sem symlink: /mnt/android_storage continua acessível diretamente.
            }
        }
        // DNS público no MVP (o Android não expõe /etc/resolv.conf à app).
        writeConfigFile(
            File(rootfsDir, "etc/resolv.conf"),
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n",
        )
        writeConfigFile(
            File(rootfsDir, "etc/hosts"),
            "127.0.0.1 localhost\n::1 localhost\n",
        )
        installGlibcCompat(rootfsDir)
    }

    /**
     * Em rootfs glibc (Ubuntu/Debian), instala a libraria de compatibilidade de
     * hard links e regista-a em `/etc/ld.so.preload`. Sem isto o `apt`/`dpkg`
     * falha ao criar backups como `/var/lib/dpkg/status-old`.
     */
    private fun installGlibcCompat(rootfsDir: File) {
        if (!isGlibcRootfs(rootfsDir)) return
        val bytes = compatLibrary?.invoke() ?: return
        val libDir = File(rootfsDir, "usr/local/lib")
        if (!libDir.exists()) {
            File(rootfsDir, "usr/local").mkdirs()
            libDir.mkdirs()
        }
        chmod(File(rootfsDir, "usr/local"), 0b111_101_101)
        chmod(libDir, 0b111_101_101)
        val library = File(libDir, "liblinkfix.so")
        if (Files.isSymbolicLink(library.toPath()) || library.isDirectory) {
            deleteIfExistsOrEmpty(library)
        }
        library.writeBytes(bytes)
        chmod(library, 0b111_101_101)
        writeConfigFile(
            File(rootfsDir, "etc/ld.so.preload"),
            "/usr/local/lib/liblinkfix.so\n",
        )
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
     * Escreve um ficheiro de configuração do rootfs. Se existir um symlink (ex.:
     * `/etc/resolv.conf -> /run/...` em algumas distros), o link é removido para
     * não seguirmos um caminho absoluto fora do rootfs no sistema anfitrião.
     */
    private fun writeConfigFile(file: File, content: String) {
        file.parentFile?.mkdirs()
        val path = file.toPath()
        if (Files.isSymbolicLink(path) || file.isDirectory) {
            deleteIfExistsOrEmpty(file)
        } else if (file.exists() && file.canWrite()) {
            file.writeText(content)
            return
        }
        try {
            file.writeText(content)
        } catch (_: IOException) {
            // Symlink pendente ou permissões estranhas: remove e cria de novo.
            file.delete()
            file.writeText(content)
        }
        chmod(file, 0b110_100_100)
    }

    private fun deleteIfExistsOrEmpty(file: File) {
        val path = file.toPath()
        if (Files.isSymbolicLink(path) || file.isFile) {
            file.delete()
        } else if (file.isDirectory && file.list()?.isEmpty() == true) {
            file.delete()
        }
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
                if (dest.exists() && !dest.isDirectory) dest.delete()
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
                Os.symlink(linkTarget, dest.absolutePath)
            }

            entry.isLink -> {
                val rawTarget = RootfsPaths.sanitizeEntryName(entry.linkName) ?: return
                val targetRelative = if (stripPrefix != null && rawTarget.startsWith("$stripPrefix/")) {
                    rawTarget.removePrefix("$stripPrefix/")
                } else {
                    rawTarget
                }
                val existing = File(root, targetRelative)
                if (existing.exists()) {
                    deleteIfExists(dest)
                    dest.parentFile?.mkdirs()
                    try {
                        Os.link(existing.absolutePath, dest.absolutePath)
                    } catch (_: Exception) {
                        // Em Android (SELinux/f2fs) hard links em dados de apps
                        // falham com EACCES/EPERM; copiamos o conteúdo mantendo o
                        // modo para o rootfs continuar funcional.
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

            // Dispositivos, FIFOs, etc. não são suportados sem root: ignorar.
            else -> Unit
        }
    }

    /**
     * Garante que nenhum diretório pai é um symlink (evita que uma entrada
     * posterior escreva fora do rootfs através de um link criado antes).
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
                val target = Os.readlink(existing.absolutePath)
                Os.symlink(target, dest.absolutePath)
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
            // Permissões são "nice to have"; a app é dona dos ficheiros.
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
        const val BUFFER_SIZE = 64 * 1024
    }
}
