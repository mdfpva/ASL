package com.mdfpva.asl.core.file

/**
 * Returns the extension used for MIME lookup. A leading dot in a hidden
 * filename (for example `.bash_history`) is not an extension separator.
 */
internal fun mimeLookupExtension(displayName: String): String {
    val lastDot = displayName.lastIndexOf('.')
    if (lastDot <= 0 || lastDot == displayName.lastIndex) return ""
    return displayName.substring(lastDot + 1).lowercase()
}

/**
 * Classifies a short sample as UTF-8 text. This is intentionally conservative:
 * binary files and malformed UTF-8 stay with their extension/provider MIME.
 */
internal fun looksLikeUtf8Text(sample: ByteArray): Boolean {
    if (sample.isEmpty() || sample.any { it == 0.toByte() }) return false
    return runCatching {
        val decoded = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(sample))
        var textCharacters = 0
        var controlCharacters = 0
        while (decoded.hasRemaining()) {
            val character = decoded.get().code
            if (character == '\n'.code || character == '\r'.code || character == '\t'.code || character == '\u000c'.code) {
                textCharacters++
            } else if (Character.isISOControl(character)) {
                controlCharacters++
            } else {
                textCharacters++
            }
        }
        textCharacters > 0 && controlCharacters == 0
    }.getOrDefault(false)
}
