package com.mdfpva.asl.presentation.terminal

import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalUiColorsTest {

    @Test
    fun `key bar buttons and borders are readable`() {
        assertTrue(contrast(TerminalUiColors.BUTTON_TEXT, TerminalUiColors.BUTTON_BG) >= 7.0)
        assertTrue(contrast(TerminalUiColors.BUTTON_BORDER, TerminalUiColors.PANEL) >= 4.5)
        assertTrue(contrast(TerminalUiColors.BUTTON_DISABLED_TEXT, TerminalUiColors.BUTTON_BG) >= 4.5)
    }

    @Test
    fun `active modifier buttons stand out`() {
        assertTrue(contrast(TerminalUiColors.ACTIVE_TEXT, TerminalUiColors.ACTIVE_BG) >= 7.0)
        assertTrue(contrast(TerminalUiColors.ACTIVE_BG, TerminalUiColors.PANEL) >= 7.0)
        assertTrue(contrast(TerminalUiColors.ACTIVE_BORDER, TerminalUiColors.ACTIVE_BG) >= 1.5)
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
}
