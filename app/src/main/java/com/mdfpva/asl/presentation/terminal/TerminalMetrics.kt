package com.mdfpva.asl.presentation.terminal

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
