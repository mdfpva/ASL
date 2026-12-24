package com.mdfpva.wslandroid.core.rootfs

import java.io.File
import java.security.MessageDigest

/**
 * Cálculo de SHA256 em streaming (sem carregar o ficheiro inteiro para memória).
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
