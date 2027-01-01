package com.mdfpva.asl.data.repository

import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal fun checkedStoragePath(file: File, roots: List<File>): File {
    val target = file.canonicalFile
    if (roots.none { target.toPath().startsWith(it.canonicalFile.toPath()) }) {
        throw IOException("This path is outside the available storage folders.")
    }
    return target
}

/** Validate a shared-storage delete path without resolving its final symlink. */
internal fun checkedStorageDeletionPath(file: File, roots: List<File>): File {
    val target = file.toPath().toAbsolutePath().normalize()
    val validRoot = roots.asSequence().map { it.canonicalFile.toPath() }
        .firstOrNull { target.startsWith(it) }
        ?: throw IOException("This path is outside the available storage folders.")
    if (target == validRoot) return target.toFile()
    val parent = target.parent?.toFile()?.canonicalFile?.toPath()
        ?: throw IOException("Invalid storage deletion path.")
    if (!parent.startsWith(validRoot)) throw IOException("This path is outside the available storage folders.")
    if (!Files.isSymbolicLink(target) && !target.toFile().canonicalFile.toPath().startsWith(validRoot)) {
        throw IOException("This path is outside the available storage folders.")
    }
    return target.toFile()
}

/** Rename in the same folder; let the filesystem check parent permissions. */
internal fun renameSharedStorageItem(item: File, newName: String) {
    if (item.name == newName) return
    val parent = item.parentFile ?: throw IOException("Cannot rename a storage root.")
    val destination = File(parent, newName)
    if (Files.exists(destination.toPath(), NOFOLLOW_LINKS)) {
        throw IOException("An item with that name already exists.")
    }
    try {
        Files.move(item.toPath(), destination.toPath())
    } catch (_: FileAlreadyExistsException) {
        throw IOException("An item with that name already exists.")
    } catch (error: IOException) {
        throw IOException("Could not rename this shared-storage item.", error)
    }
}
