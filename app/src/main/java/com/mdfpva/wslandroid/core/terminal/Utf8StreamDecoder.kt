package com.mdfpva.wslandroid.core.terminal

/**
 * Decodifica UTF-8 em streaming, guardando bytes incompletos entre leituras
 * (um caractere multibyte pode ser dividido em dois reads do PTY).
 */
internal class Utf8StreamDecoder {
    private var pending: ByteArray = ByteArray(0)

    fun decode(data: ByteArray, offset: Int, length: Int): String {
        if (length <= 0) return ""
        val incoming = data.copyOfRange(offset, offset + length)
        val bytes = if (pending.isEmpty()) incoming else pending + incoming

        val completeLength = completePrefixLength(bytes)
        val decodableLength = if (completeLength < bytes.size) completeLength else bytes.size
        pending = if (decodableLength < bytes.size) {
            bytes.copyOfRange(decodableLength, bytes.size)
        } else {
            ByteArray(0)
        }
        if (decodableLength == 0) return ""
        return String(bytes, 0, decodableLength, Charsets.UTF_8)
    }

    private fun completePrefixLength(bytes: ByteArray): Int {
        var index = bytes.size - 1
        var continuationBytes = 0
        while (index >= 0 && (bytes[index].toInt() and 0xC0) == 0x80) {
            index--
            continuationBytes++
        }
        if (index < 0) return bytes.size
        val lead = bytes[index].toInt() and 0xFF
        val expectedLength = when {
            lead and 0x80 == 0 -> 1
            lead and 0xE0 == 0xC0 -> 2
            lead and 0xF0 == 0xE0 -> 3
            lead and 0xF8 == 0xF0 -> 4
            else -> 1
        }
        val available = continuationBytes + 1
        return if (available >= expectedLength) bytes.size else index
    }
}
