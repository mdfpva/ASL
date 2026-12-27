package com.mdfpva.asl.core.rootfs

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes

enum class RootfsEntryType {
    DIRECTORY,
    FILE,
    SYMBOLIC_LINK,
    OTHER,
}

data class RootfsFileEntry(
    val name: String,
    val relativePath: String,
    val type: RootfsEntryType,
    val sizeBytes: Long,
)

/**
 * Lists rootfs entries without following symbolic links and previews small
 * regular text files. Paths are always relative to [rootfsDir].
 */
class RootfsFileBrowser(
    rootfsDir: File,
    private val maxPreviewBytes: Long = DEFAULT_MAX_PREVIEW_BYTES,
) {
    private val root = rootfsDir.toPath().toAbsolutePath().normalize()

    fun listDirectory(relativePath: String): Result<List<RootfsFileEntry>> = runCatching {
        val directory = resolveSafe(relativePath)
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("This path is not a directory.")
        }

        Files.newDirectoryStream(directory).use { entries ->
            entries.map { path ->
                val type = when {
                    Files.isSymbolicLink(path) -> RootfsEntryType.SYMBOLIC_LINK
                    Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) -> RootfsEntryType.DIRECTORY
                    Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) -> RootfsEntryType.FILE
                    else -> RootfsEntryType.OTHER
                }
                val entryRelativePath = root.relativize(path.toAbsolutePath().normalize())
                    .toString()
                    .replace(File.separatorChar, '/')
                RootfsFileEntry(
                    name = path.fileName.toString(),
                    relativePath = entryRelativePath,
                    type = type,
                    sizeBytes = if (type == RootfsEntryType.FILE) Files.size(path) else 0L,
                )
            }.sortedWith(
                compareBy<RootfsFileEntry> { it.type != RootfsEntryType.DIRECTORY }
                    .thenBy { it.name.lowercase() },
            )
        }
    }

    fun readText(relativePath: String): Result<String> = runCatching {
        val file = resolveSafe(relativePath)
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Only regular files can be previewed.")
        }
        val size = Files.size(file)
        if (size > maxPreviewBytes) {
            throw IOException("File is too large to preview (maximum ${maxPreviewBytes} bytes).")
        }
        val bytes = Files.readAllBytes(file)
        if (bytes.any { it == 0.toByte() }) {
            throw IOException("This file appears to be binary and cannot be previewed as text.")
        }
        String(bytes, StandardCharsets.UTF_8)
    }

    fun createDirectory(parentPath: String, name: String): Result<Unit> = runCatching {
        validateName(name)
        val parent = resolveSafe(parentPath)
        if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("The destination is not a directory.")
        }
        Files.createDirectory(parent.resolve(name))
    }

    fun rename(relativePath: String, newName: String): Result<Unit> = runCatching {
        validateName(newName)
        if (relativePath.isEmpty()) throw IOException("The root filesystem cannot be renamed.")
        val source = resolveSafe(relativePath)
        if (source == root || !Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("The item no longer exists.")
        }
        val parentRelative = relativePath.substringBeforeLast('/', missingDelimiterValue = "")
        val parent = resolveSafe(parentRelative)
        val destination = parent.resolve(newName)
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("An item with that name already exists.")
        }
        Files.move(source, destination)
    }

    fun delete(relativePath: String): Result<Unit> = runCatching {
        if (relativePath.isEmpty()) throw IOException("The root filesystem cannot be deleted.")
        val target = resolveSafe(relativePath)
        if (target == root || !Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("The item no longer exists.")
        }
        Files.walkFileTree(
            target,
            object : SimpleFileVisitor<java.nio.file.Path>() {
                override fun visitFile(
                    file: java.nio.file.Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    directory: java.nio.file.Path,
                    error: IOException?,
                ): FileVisitResult {
                    if (error != null) throw error
                    Files.delete(directory)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun validateName(name: String) {
        if (
            name.isBlank() ||
            name == "." ||
            name == ".." ||
            name.contains('/') ||
            name.contains('\u0000')
        ) {
            throw IOException("Enter a valid name without path separators.")
        }
    }

    private fun resolveSafe(relativePath: String) = run {
        if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("The distribution root filesystem is unavailable.")
        }
        if (relativePath.startsWith('/')) {
            throw IOException("Absolute paths are not allowed.")
        }

        val segments = relativePath.split('/')
            .filter { it.isNotEmpty() && it != "." }
        if (segments.any { it == ".." }) {
            throw IOException("Parent-directory paths are not allowed.")
        }

        var current = root
        segments.forEach { segment ->
            current = current.resolve(segment).normalize()
            if (!current.startsWith(root) || Files.isSymbolicLink(current)) {
                throw IOException("Symbolic links and paths outside the root filesystem are not followed.")
            }
        }
        current
    }

    companion object {
        const val DEFAULT_MAX_PREVIEW_BYTES = 256L * 1024L
    }
}
