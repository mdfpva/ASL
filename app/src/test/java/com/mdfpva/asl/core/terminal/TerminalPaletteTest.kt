package com.mdfpva.asl.core.terminal

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalPaletteTest {

    @Test
    fun `default terminal text has strong contrast on the dark background`() {
        assertTrue(contrast(TerminalPalette.DEFAULT_FG, TerminalPalette.DEFAULT_BG) >= 7.0)
    }

    @Test
    fun `all sixteen ANSI colors are readable on the dark background`() {
        for (index in 0 until 16) {
            val ratio = contrast(TerminalPalette.ANSI[index], TerminalPalette.DEFAULT_BG)
            assertTrue("ANSI color $index contrast=$ratio", ratio >= 4.5)
        }
    }

    @Test
    fun `selected text has strong contrast on the selection background`() {
        assertTrue(contrast(TerminalPalette.DEFAULT_FG, TerminalPalette.SELECTION_BG) >= 7.0)
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val lighter = maxOf(la, lb)
        val darker = minOf(la, lb)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((argb ushr shift) and 0xFF) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
    @Test
    fun `readable foreground adapts to light and dark backgrounds`() {
        val whiteBackground = TerminalPalette.ansi(7)
        val readableOnWhite = TerminalPalette.readableForeground(whiteBackground)
        assertTrue(contrast(readableOnWhite, whiteBackground) >= 4.5)

        val darkBackground = TerminalPalette.DEFAULT_BG
        assertEquals(TerminalPalette.DEFAULT_FG, TerminalPalette.readableForeground(darkBackground))
    }

}
