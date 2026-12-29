package com.mdfpva.asl.core.terminal

import kotlin.math.pow

/**
 * High-contrast terminal colors. The terminal always uses a dark background,
 * so the standard ANSI colors are tuned for readability on [DEFAULT_BG]
 * (including the "black" slots, which are otherwise nearly invisible).
 */
object TerminalPalette {
    const val DEFAULT_FG = 0xFFF8FAFC.toInt()
    const val DEFAULT_BG = 0xFF0B1220.toInt()
    const val SELECTION_BG = 0xFF1E3A8A.toInt()

    /**
     * 256-color palette: indices 0..15 are the tuned ANSI colors, 16..231 are
     * the standard 6x6x6 color cube, and 232..255 are the standard grayscale
     * ramp.
     */
    val ANSI: IntArray = IntArray(256).also { p ->
        val base = intArrayOf(
            // Normal ANSI colors (0..7).
            0x7C8BA1, 0xFF7B72, 0x56D364, 0xF2CC60,
            0x79C0FF, 0xF778BA, 0x39D0D8, 0xF0F6FC,
            // Bright ANSI colors (8..15).
            0xA5B4C8, 0xFFA198, 0x7EE787, 0xF8E3A1,
            0xA5D6FF, 0xFF9BCE, 0x76E3EA, 0xFFFFFF,
        )
        for (i in 0 until 16) p[i] = (0xFF shl 24) or base[i]
        val levels = intArrayOf(0, 95, 135, 175, 215, 255)
        var index = 16
        for (r in 0 until 6) for (g in 0 until 6) for (b in 0 until 6) {
            p[index++] = (0xFF shl 24) or (levels[r] shl 16) or (levels[g] shl 8) or levels[b]
        }
        for (i in 0 until 24) {
            val v = 8 + i * 10
            p[index++] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    fun ansi(index: Int): Int = ANSI[index.coerceIn(0, 255)]

    /** WCAG relative luminance of an opaque ARGB color. */
    fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((argb ushr shift) and 0xFF) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** WCAG contrast ratio between two opaque ARGB colors. */
    fun contrastRatio(first: Int, second: Int): Double {
        val a = relativeLuminance(first)
        val b = relativeLuminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    /**
     * Keeps [preferred] when it is readable on [background]; otherwise chooses
     * near-white or near-black, whichever has the stronger contrast. Used when
     * only one side of a cell is colored and the default other side would be
     * invisible (for example white text on an ANSI white background).
     */
    fun readableForeground(background: Int, preferred: Int = DEFAULT_FG): Int {
        if (contrastRatio(preferred, background) >= 4.5) return preferred
        val dark = 0xFF0B1220.toInt()
        return if (contrastRatio(dark, background) > contrastRatio(DEFAULT_FG, background)) {
            dark
        } else {
            DEFAULT_FG
        }
    }
}
