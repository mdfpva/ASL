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
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPInputStream

/**
 * Extrai um rootfs `.tar.gz` (Alpine minirootfs) para um diretório da app.
 *
 * - Valida todos os caminhos (sem `..`, sem absolutos, sem escrita através de
 *   symlinks já extraídos).
 * - Recria symlinks com `Os.symlink` (preserva links absolutos como
 *   `/bin/sh -> /bin/busybox`, que passam a resolver dentro do rootfs).
 * - Preserva as permissões POSIX (executável para o BusyBox e afins).
 * - Emite progresso (0..1) baseado nos bytes comprimidos já lidos.
 */
class RootfsExtractor {

    fun extract(archive: File, targetDir: File): Flow<Float?> = flow {
        if (targetDir.exists() && !targetDir.deleteRecursively()) {
            throw IOException("Não foi possível limpar ${targetDir.absolutePath}")
        }
        if (!targetDir.mkdirs() && !targetDir.isDirectory) {
            throw IOException("Não foi possível criar ${targetDir.absolutePath}")
        }
        val root = targetDir.canonicalFile
        val archiveLength = archive.length().coerceAtLeast(1L)
        val counting = CountingInputStream(BufferedInputStream(FileInputStream(archive), BUFFER_SIZE))
        GZIPInputStream(counting, BUFFER_SIZE).use { gzip ->
            TarArchiveInputStream(gzip).use { tar ->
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
                    extractEntry(tar, entry, root)
                }
            }
        }
        emit(1f)
    }.flowOn(Dispatchers.IO)

    /**
     * Cria a estrutura mínima esperada pelo PRoot e configura DNS/hosts.
     * Deve ser chamado depois de [extract] ter terminado com sucesso.
     */
    fun prepareRootfs(rootfsDir: File) {
        listOf("root", "tmp", "dev", "dev/shm", "proc", "sys", "mnt/android_storage", "etc")
            .forEach { relative ->
                val dir = File(rootfsDir, relative)
                if (!dir.exists()) dir.mkdirs()
            }
        // /tmp escrevível por todos (o shell corre como fake-root, uid real da app).
        chmod(File(rootfsDir, "tmp"), 0b111_111_111)
        // DNS público no MVP (o Android não expõe /etc/resolv.conf à app).
        File(rootfsDir, "etc/resolv.conf").apply {
            parentFile?.mkdirs()
            writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        }
        File(rootfsDir, "etc/hosts").writeText(
            "127.0.0.1 localhost\n::1 localhost\n",
        )
    }

    private fun extractEntry(tar: TarArchiveInputStream, entry: TarArchiveEntry, root: File) {
        val relative = RootfsPaths.sanitizeEntryName(entry.name) ?: return
        val dest = File(root, relative)
        if (!dest.toPath().normalize().startsWith(root.toPath())) {
            throw IOException("Entrada tar fora do rootfs: ${entry.name}")
        }
        ensureSafeParentDirs(root, relative)

        when {
            entry.isDirectory -> {
                if (dest.exists() && !dest.isDirectory) dest.delete()
                if (!dest.exists() && !dest.mkdirs()) {
                    throw IOException("Não foi possível criar diretório ${dest.absolutePath}")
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
                val targetRelative = RootfsPaths.sanitizeEntryName(entry.linkName) ?: return
                val existing = File(root, targetRelative)
                if (existing.exists()) {
                    deleteIfExists(dest)
                    dest.parentFile?.mkdirs()
                    Os.link(existing.absolutePath, dest.absolutePath)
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
                throw IOException("Caminho inseguro no arquivo (symlink intermédio): $relativePath")
            }
            if (!next.exists()) {
                if (!next.mkdirs() && !next.isDirectory) {
                    throw IOException("Não foi possível criar ${next.absolutePath}")
                }
            } else if (!next.isDirectory) {
                throw IOException("Caminho inseguro no arquivo (pai não é diretório): $relativePath")
            }
            current = next
        }
    }

    private fun deleteIfExists(file: File) {
        if (Files.isSymbolicLink(file.toPath()) || file.isFile) {
            if (!file.delete()) throw IOException("Não foi possível remover ${file.absolutePath}")
        } else if (file.isDirectory) {
            throw IOException("Entrada tar colide com um diretório existente: ${file.absolutePath}")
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
