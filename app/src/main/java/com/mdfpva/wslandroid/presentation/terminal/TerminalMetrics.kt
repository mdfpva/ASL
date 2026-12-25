package com.mdfpva.wslandroid.presentation.terminal

/** Métricas reais do texto do terminal, medidas com o `TextMeasurer` do Compose. */
internal data class TerminalLineMetrics(
    val firstLinePx: Float,
    val lineAdvancePx: Float,
    val cellWidthPx: Float,
)

/**
 * Número de linhas que cabem em [availableHeightPx] sem cortar a última linha.
 * A altura total de `n` linhas é `firstLineHeightPx + (n - 1) * lineAdvancePx`.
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
 * Número de colunas que cabem em [availableWidthPx] sem a última coluna
 * ultrapassar a largura visível.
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
