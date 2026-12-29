package com.mdfpva.asl.presentation.terminal

import com.mdfpva.asl.core.terminal.TerminalPalette

/**
 * Terminal-specific ARGB palette. The terminal is always dark, so its key bar
 * and selection actions use explicit high-contrast colors independent of the
 * system light/dark Material theme.
 */
object TerminalUiColors {
    const val BACKGROUND = TerminalPalette.DEFAULT_BG
    const val PANEL = 0xFF0F172A.toInt()
    const val BUTTON_BG = 0xFF1E293B.toInt()
    const val BUTTON_TEXT = 0xFFF8FAFC.toInt()
    const val BUTTON_BORDER = 0xFF94A3B8.toInt()
    const val BUTTON_DISABLED_TEXT = 0xFF94A3B8.toInt()
    const val BUTTON_DISABLED_BORDER = 0xFF475569.toInt()
    const val ACTIVE_BG = 0xFFFBBF24.toInt()
    const val ACTIVE_TEXT = 0xFF0B1220.toInt()
    const val ACTIVE_BORDER = 0xFFFFFFFF.toInt()
    const val SELECTION_BG = TerminalPalette.SELECTION_BG
    const val SELECTION_HANDLE = 0xFF7DD3FC.toInt()
}
