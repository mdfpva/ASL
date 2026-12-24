package com.mdfpva.wslandroid.core.terminal

/**
 * Buffer de texto do terminal (MVP, sem cores).
 *
 * - Suporta escrita sequencial, `\n`, `\r` (volta ao início da linha e
 *   sobrescreve), `\b` (recua um caractere) e tabulações.
 * - Remove sequências de escape ANSI (CSI, OSC e ESC de 2 caracteres) para
 *   que o ecrã fique legível sem interpretar cores.
 * - Trata comandos CSI básicos de edição: `K` (apagar linha), `J` (limpar
 *   ecrã), `C`/`D` (cursor), `G` (coluna).
 * - Limita o scrollback a [maxLines] linhas.
 */
class TerminalTextBuffer(
    private val maxLines: Int = DEFAULT_MAX_LINES,
) {
    private val lines = arrayListOf(StringBuilder())
    private var col = 0
    private var escapeState = EscapeState.NONE
    private val csiParams = StringBuilder()

    private enum class EscapeState { NONE, ESC, CSI, OSC, OSC_ESC }

    /** Processa um pedaço de saída e devolve o texto completo atual. */
    @Synchronized
    fun append(text: CharSequence): String {
        for (ch in text) {
            consume(ch)
        }
        return snapshot()
    }

    @Synchronized
    fun snapshot(): String = lines.joinToString(separator = "\n") { it.toString() }

    @Synchronized
    fun clear() {
        lines.clear()
        lines.add(StringBuilder())
        col = 0
        escapeState = EscapeState.NONE
        csiParams.setLength(0)
    }

    private fun consume(ch: Char) {
        when (escapeState) {
            EscapeState.NONE -> consumeNormal(ch)
            EscapeState.ESC -> consumeEscape(ch)
            EscapeState.CSI -> consumeCsi(ch)
            EscapeState.OSC -> consumeOsc(ch)
            EscapeState.OSC_ESC -> consumeOscEsc(ch)
        }
    }

    private fun consumeNormal(ch: Char) {
        when (ch) {
            ESC -> escapeState = EscapeState.ESC
            '\r' -> col = 0
            '\n' -> newLine()
            '\b' -> if (col > 0) col--
            '\t' -> {
                val spaces = TAB_WIDTH - (col % TAB_WIDTH)
                repeat(spaces) { putChar(' ') }
            }
            else -> {
                if (ch == '\u0007') return // BEL: ignorar
                if (ch >= ' ' || ch == '\t') putChar(ch)
            }
        }
    }

    private fun consumeEscape(ch: Char) {
        when (ch) {
            '[' -> {
                escapeState = EscapeState.CSI
                csiParams.setLength(0)
            }
            ']' -> escapeState = EscapeState.OSC
            ESC -> Unit // ESC duplicado: continuar à espera
            else -> escapeState = EscapeState.NONE // sequência de 2 caracteres: ignorar
        }
    }

    private fun consumeCsi(ch: Char) {
        when {
            ch in '0'..'9' || ch == ';' || ch == '?' || ch == '>' || ch == '!' || ch == ':' -> {
                if (csiParams.length < MAX_CSI_PARAMS) csiParams.append(ch)
            }
            ch in '@'..'~' -> {
                handleCsi(ch, csiParams.toString())
                escapeState = EscapeState.NONE
            }
            ch == ESC -> escapeState = EscapeState.ESC
            ch == '\n' -> {
                escapeState = EscapeState.NONE
                newLine()
            }
            ch == '\r' -> {
                escapeState = EscapeState.NONE
                col = 0
            }
            else -> escapeState = EscapeState.NONE
        }
    }

    private fun consumeOsc(ch: Char) {
        when (ch) {
            '\u0007' -> escapeState = EscapeState.NONE
            ESC -> escapeState = EscapeState.OSC_ESC
            else -> Unit
        }
    }

    private fun consumeOscEsc(ch: Char) {
        when (ch) {
            '\\' -> escapeState = EscapeState.NONE
            ESC -> escapeState = EscapeState.OSC_ESC
            else -> escapeState = EscapeState.OSC
        }
    }

    private fun handleCsi(finalChar: Char, rawParams: String) {
        val numeric = rawParams
            .substringBefore(';')
            .trimStart('?', '>', '!')
            .toIntOrNull()
        when (finalChar) {
            'K' -> eraseLine(numeric ?: 0)
            'J' -> eraseDisplay(numeric ?: 0)
            'C' -> col += (numeric ?: 1).coerceAtLeast(1)
            'D' -> col = (col - (numeric ?: 1).coerceAtLeast(1)).coerceAtLeast(0)
            'G' -> col = ((numeric ?: 1) - 1).coerceAtLeast(0)
            else -> Unit // 'm' (cores), 'H'/'f' (posição), etc.: ignorados no MVP
        }
    }

    private fun eraseLine(mode: Int) {
        val line = lines.last()
        when (mode) {
            2 -> line.setLength(0)
            0 -> if (col < line.length) line.setLength(col)
            1 -> {
                val end = col.coerceAtMost(if (line.isEmpty()) 0 else line.length - 1)
                for (i in 0..end.coerceAtMost(line.length - 1)) line.setCharAt(i, ' ')
            }
        }
    }

    private fun eraseDisplay(mode: Int) {
        if (mode == 2 || mode == 3) {
            lines.clear()
            lines.add(StringBuilder())
            col = 0
        } else if (mode == 0) {
            val line = lines.last()
            if (col < line.length) line.setLength(col)
        }
    }

    private fun putChar(ch: Char) {
        val line = lines.last()
        if (col < line.length) {
            line.setCharAt(col, ch)
        } else {
            while (line.length < col) line.append(' ')
            line.append(ch)
        }
        col++
    }

    private fun newLine() {
        lines.add(StringBuilder())
        col = 0
        while (lines.size > maxLines) {
            lines.removeAt(0)
        }
    }

    private companion object {
        const val ESC = '\u001b'
        const val TAB_WIDTH = 8
        const val MAX_CSI_PARAMS = 32
        const val DEFAULT_MAX_LINES = 2000
    }
}
