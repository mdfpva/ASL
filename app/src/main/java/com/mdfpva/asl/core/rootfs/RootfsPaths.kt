package com.mdfpva.asl.core.rootfs

/**
 * Pure (Android-free) utilities for validating paths from tar archives.
 */
object RootfsPaths {

    /**
     * Converts a tar entry name to a safe relative path inside the
     * rootfs, or returns null if the entry is invalid or unsafe.
     *
     * Rejects absolute paths, ".." segments, empty names, and NUL characters.
     * Accepts and removes "./" prefixes and duplicate slashes.
     */
    fun sanitizeEntryName(rawName: String): String? {
        if (rawName.isEmpty() || rawName.contains('\u0000')) return null
        if (rawName.startsWith("/")) return null
        val parts = rawName.split('/')
            .filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return null
        if (parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }
}
