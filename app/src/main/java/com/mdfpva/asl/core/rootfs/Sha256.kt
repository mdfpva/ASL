package com.mdfpva.asl.core.rootfs

import java.io.File
import java.security.MessageDigest

/**
 * Calculates SHA256 as a stream without loading the entire file into memory.
 */
object Sha256 {

    fun ofFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
