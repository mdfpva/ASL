package com.mdfpva.wslandroid.core.terminal

/** Codificação de teclas/entrada para bytes esperados pelo PTY. */
object TerminalKeys {
    enum class Direction { UP, DOWN, RIGHT, LEFT }

    fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\r").replace('\n', '\r')

    /**
     * Se [ctrlActive] estiver ativo, transforma o primeiro caractere no seu
     * código de controlo (ex.: Ctrl+C -> 0x03, Ctrl+[ -> ESC).
     */
    fun encodeText(raw: String, ctrlActive: Boolean): String {
        val normalized = normalizeNewlines(raw)
        if (!ctrlActive || normalized.isEmpty()) return normalized
        val mapped = ctrlChar(normalized[0]) ?: return normalized
        return mapped + normalized.substring(1)
    }

    fun ctrlChar(ch: Char): String? {
        val lower = ch.lowercaseChar()
        return when {
            lower in 'a'..'z' -> ((lower - 'a' + 1).toChar()).toString()
            ch == '@' || ch == ' ' -> "\u0000"
            ch == '[' -> "\u001b"
            ch == '\\' -> "\u001c"
            ch == ']' -> "\u001d"
            ch == '^' -> "\u001e"
            ch == '_' -> "\u001f"
            ch == '?' -> "\u007f"
            else -> null
        }
    }

    fun arrow(direction: Direction, appCursorKeys: Boolean): String {
        val prefix = if (appCursorKeys) "\u001bO" else "\u001b["
        val code = when (direction) {
            Direction.UP -> 'A'
            Direction.DOWN -> 'B'
            Direction.RIGHT -> 'C'
            Direction.LEFT -> 'D'
        }
        return prefix + code
    }

    fun home(appCursorKeys: Boolean): String =
        if (appCursorKeys) "\u001bOH" else "\u001b[H"

    fun end(appCursorKeys: Boolean): String =
        if (appCursorKeys) "\u001bOF" else "\u001b[F"

    fun backspace(): String = "\u007f"

    fun delete(): String = "\u001b[3~"

    fun enter(): String = "\r"

    fun escape(): String = "\u001b"

    fun tab(shift: Boolean = false): String = if (shift) "\u001b[Z" else "\t"
}
