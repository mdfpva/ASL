package com.mdfpva.asl.presentation.terminal

internal const val MIN_FONT_SCALE = 0.15f
internal const val MAX_FONT_SCALE = 2.5f
internal const val FIT_COLUMNS = 120

// Bound grid allocations and keep 2,000 history lines within the snapshot budget.
internal const val MAX_VIEWPORT_COLS = 320
internal const val MAX_VIEWPORT_ROWS = 180

/** Find the largest fitting size using actual glyph widths, including Android font scaling. */
internal fun fitTerminalScale(widthPx: Float, measureCell: (Float) -> Float): Float {
    fun fits(scale: Float) = visibleTerminalCols(widthPx, measureCell(scale)) >= FIT_COLUMNS
    if (fits(1f)) return 1f
    var low = MIN_FONT_SCALE
    var high = 1f
    repeat(10) {
        val mid = (low + high) / 2f
        if (fits(mid)) low = mid else high = mid
    }
    return low
}

/** Actual terminal text metrics, measured with Compose's `TextMeasurer`. */
internal data class TerminalLineMetrics(
    val firstLinePx: Float,
    val lineAdvancePx: Float,
    val cellWidthPx: Float,
)

/**
 * Number of lines that fit within [availableHeightPx] without clipping the last
 * line. The total height of `n` lines is
 * `firstLineHeightPx + (n - 1) * lineAdvancePx`.
 */
internal fun visibleTerminalRows(
    availableHeightPx: Float,
    firstLineHeightPx: Float,
    lineAdvancePx: Float,
    minRows: Int = 5,
): Int {
    val advance = lineAdvancePx.coerceAtLeast(1f)
    if (availableHeightPx < firstLineHeightPx) return minRows
    val extra = (availableHeightPx - firstLineHeightPx - 0.5f).coerceAtLeast(0f)
    val rows = 1 + (extra / advance).toInt()
    return rows.coerceAtLeast(minRows)
}

/**
 * Number of columns that fit within [availableWidthPx] without the last column
 * extending beyond the visible width.
 */
internal fun visibleTerminalCols(
    availableWidthPx: Float,
    cellWidthPx: Float,
    minCols: Int = 1,
): Int {
    val cell = cellWidthPx.coerceAtLeast(1f)
    if (availableWidthPx < cell) return minCols
    val cols = ((availableWidthPx - 0.5f) / cell).toInt()
    return cols.coerceAtLeast(minCols)
}
