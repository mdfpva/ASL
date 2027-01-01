package com.mdfpva.asl.core.terminal

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Persists the main terminal buffer per distro in app-private storage. Files
 * are written atomically and compressed; a missing or corrupt file is treated
 * as no saved history.
 */
class TerminalHistoryStore(
    private val directory: File,
) {
    @Synchronized
    fun load(distroId: String): TerminalSnapshot? {
        val file = fileFor(distroId)
        if (!file.isFile) return null
        return try {
            FileInputStream(file).use { raw ->
                GZIPInputStream(raw).buffered().use { TerminalSnapshotCodec.decode(it) }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Synchronized
    fun save(distroId: String, snapshot: TerminalSnapshot) {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create terminal history directory: $directory")
        }
        val target = fileFor(distroId)
        val temp = File(directory, "${target.name}.tmp")
        try {
            FileOutputStream(temp).use { output ->
                GZIPOutputStream(output).buffered().use { gzip ->
                    TerminalSnapshotCodec.encode(snapshot, gzip)
                }
            }
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    @Synchronized
    fun clear(distroId: String) {
        val file = fileFor(distroId)
        if (file.exists()) file.delete()
        val temp = File(directory, "${file.name}.tmp")
        if (temp.exists()) temp.delete()
    }

    private fun fileFor(distroId: String): File {
        val safeId = distroId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(directory, "$safeId.snapshot.gz")
    }
}
