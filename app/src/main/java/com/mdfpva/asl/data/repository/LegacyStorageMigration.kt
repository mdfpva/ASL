package com.mdfpva.asl.data.repository

import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Copies the previous shared app-private storage into a safe, namespaced folder. */
internal class LegacyStorageMigration(
    private val sourceDirectory: File,
    private val sharedDirectory: File,
) {
    fun copy(): Boolean {
        if (!sourceDirectory.isDirectory || Files.isSymbolicLink(sourceDirectory.toPath())) return false
        return runCatching {
            val destination = File(sharedDirectory, LEGACY_SHARED_FOLDER)
            if (!sharedDirectory.isDirectory && !sharedDirectory.mkdirs()) {
                throw IOException("Could not create ASL Shared.")
            }
            if (Files.isSymbolicLink(destination.toPath())) {
                throw IOException("The legacy storage copy path is unsafe.")
            }
            if (!destination.isDirectory && !destination.mkdirs()) {
                throw IOException("Could not prepare the legacy storage copy.")
            }
            val entries = sourceDirectory.listFiles()
                ?: throw IOException("Could not read the previous ASL storage.")
            entries.filterNot { it.name == "instances" }.forEach { source ->
                copyEntry(source, File(destination, source.name))
            }
            true
        }.getOrDefault(false)
    }

    private fun copyEntry(source: File, requestedDestination: File) {
        if (Files.isSymbolicLink(source.toPath())) return
        if (source.isDirectory) {
            val destination = if (
                Files.isSymbolicLink(requestedDestination.toPath()) ||
                requestedDestination.exists() && !requestedDestination.isDirectory
            ) {
                availableCopyName(requestedDestination)
            } else {
                requestedDestination
            }
            if (!destination.isDirectory && !destination.mkdirs()) {
                throw IOException("Could not copy legacy folder ${source.name}.")
            }
            val children = source.listFiles()
                ?: throw IOException("Could not read legacy folder ${source.name}.")
            children.forEach { child -> copyEntry(child, File(destination, child.name)) }
            return
        }
        if (!source.isFile) return

        if (!requestedDestination.exists() && !Files.isSymbolicLink(requestedDestination.toPath())) {
            source.copyTo(requestedDestination, overwrite = false)
            return
        }
        if (!Files.isSymbolicLink(requestedDestination.toPath()) &&
            sameFileContents(source, requestedDestination)
        ) return

        val parent = requestedDestination.parentFile ?: throw IOException("Invalid legacy storage path.")
        val extension = requestedDestination.extension.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
        val base = requestedDestination.name.removeSuffix(extension)
        var index = 1
        while (true) {
            val candidate = File(parent, "$base (legacy copy $index)$extension")
            if (!candidate.exists() && !Files.isSymbolicLink(candidate.toPath())) {
                source.copyTo(candidate, overwrite = false)
                return
            }
            if (!Files.isSymbolicLink(candidate.toPath()) && sameFileContents(source, candidate)) return
            index++
        }
    }

    private fun sameFileContents(first: File, second: File): Boolean {
        if (!second.isFile || first.length() != second.length()) return false
        first.inputStream().buffered().use { left ->
            second.inputStream().buffered().use { right ->
                val leftBuffer = ByteArray(COPY_BUFFER_SIZE)
                val rightBuffer = ByteArray(COPY_BUFFER_SIZE)
                while (true) {
                    val leftCount = left.read(leftBuffer)
                    val rightCount = right.read(rightBuffer)
                    if (leftCount != rightCount) return false
                    if (leftCount < 0) return true
                    for (index in 0 until leftCount) {
                        if (leftBuffer[index] != rightBuffer[index]) return false
                    }
                }
            }
        }
    }

    private fun availableCopyName(file: File): File {
        val parent = file.parentFile ?: throw IOException("Invalid legacy storage path.")
        val extension = file.extension.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
        val base = file.name.removeSuffix(extension)
        var index = 1
        while (true) {
            val candidate = File(parent, "$base (legacy copy $index)$extension")
            if (!candidate.exists() && !Files.isSymbolicLink(candidate.toPath())) return candidate
            index++
        }
    }

    private companion object {
        const val LEGACY_SHARED_FOLDER = "Legacy ASL storage"
        const val COPY_BUFFER_SIZE = 8 * 1024
    }
}
