package com.mdfpva.asl.core.terminal

/** Encodes keys/input as the bytes expected by the PTY. */
object TerminalKeys {
    enum class Direction { UP, DOWN, RIGHT, LEFT }

    fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\r").replace('\n', '\r')

    /**
     * Applies sticky modifiers to typed or pasted text.
     *
     * [ctrlActive] converts the first character to its control code (e.g.
     * Ctrl+C -> 0x03, Ctrl+[ -> ESC). [altActive] and [superActive] prefix the
     * input with ESC (Meta) because legacy terminal protocols have no distinct
     * encoding for Super on printable characters; special keys use xterm
     * modifier parameters instead.
     */
    fun encodeText(
        raw: String,
        ctrlActive: Boolean,
        altActive: Boolean = false,
        superActive: Boolean = false,
    ): String {
        val normalized = normalizeNewlines(raw)
        if (normalized.isEmpty()) return normalized
        val body = if (ctrlActive) {
            val mapped = ctrlChar(normalized[0])
            if (mapped == null) normalized else mapped + normalized.substring(1)
        } else {
            normalized
        }
        return if (altActive || superActive) "\u001b$body" else body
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

    fun arrow(
        direction: Direction,
        appCursorKeys: Boolean,
        ctrlActive: Boolean = false,
        altActive: Boolean = false,
        superActive: Boolean = false,
        shiftActive: Boolean = false,
    ): String {
        val code = when (direction) {
            Direction.UP -> 'A'
            Direction.DOWN -> 'B'
            Direction.RIGHT -> 'C'
            Direction.LEFT -> 'D'
        }
        val modifier = modifierParameter(ctrlActive, altActive, superActive, shiftActive)
        if (modifier != 1) return "\u001b[1;$modifier$code"
        val prefix = if (appCursorKeys) "\u001bO" else "\u001b["
        return prefix + code
    }

    fun home(
        appCursorKeys: Boolean,
        ctrlActive: Boolean = false,
        altActive: Boolean = false,
        superActive: Boolean = false,
        shiftActive: Boolean = false,
    ): String {
        val modifier = modifierParameter(ctrlActive, altActive, superActive, shiftActive)
        if (modifier != 1) return "\u001b[1;${modifier}H"
        return if (appCursorKeys) "\u001bOH" else "\u001b[H"
    }

    fun end(
        appCursorKeys: Boolean,
        ctrlActive: Boolean = false,
        altActive: Boolean = false,
        superActive: Boolean = false,
        shiftActive: Boolean = false,
    ): String {
        val modifier = modifierParameter(ctrlActive, altActive, superActive, shiftActive)
        if (modifier != 1) return "\u001b[1;${modifier}F"
        return if (appCursorKeys) "\u001bOF" else "\u001b[F"
    }

    /** Encodes an xterm tilde key such as Insert (2), Delete (3), PgUp (5) or PgDn (6). */
    fun tildeKey(
        number: Int,
        ctrlActive: Boolean = false,
        altActive: Boolean = false,
        superActive: Boolean = false,
        shiftActive: Boolean = false,
    ): String {
        val modifier = modifierParameter(ctrlActive, altActive, superActive, shiftActive)
        return if (modifier == 1) "\u001b[${number}~" else "\u001b[${number};${modifier}~"
    }

    /** xterm modifier parameter: 1 + shift(1) + alt(2) + ctrl(4) + super(8). */
    fun modifierParameter(
        ctrlActive: Boolean = false,
        altActive: Boolean = false,
        superActive: Boolean = false,
        shiftActive: Boolean = false,
    ): Int = 1 +
        (if (shiftActive) 1 else 0) +
        (if (altActive) 2 else 0) +
        (if (ctrlActive) 4 else 0) +
        (if (superActive) 8 else 0)

    fun backspace(): String = "\u007f"

    fun delete(): String = "\u001b[3~"

    fun enter(): String = "\r"

    fun escape(): String = "\u001b"

    fun tab(shift: Boolean = false): String = if (shift) "\u001b[Z" else "\t"
}
