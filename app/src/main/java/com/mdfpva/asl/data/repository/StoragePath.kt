package com.mdfpva.asl.data.repository

import java.io.File
import java.io.IOException

internal fun checkedStoragePath(file: File, roots: List<File>): File {
    val target = file.canonicalFile
    if (roots.none { target.toPath().startsWith(it.canonicalFile.toPath()) }) {
        throw IOException("This path is outside the available storage folders.")
    }
    return target
}
