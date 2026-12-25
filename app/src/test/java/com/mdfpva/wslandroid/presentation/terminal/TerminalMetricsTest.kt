package com.mdfpva.wslandroid.presentation.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalMetricsTest {

    @Test
    fun `calcula linhas sem cortar a ultima`() {
        // first=20, advance=16: 30 linhas => 20 + 29*16 = 484 <= 500
        assertEquals(30, visibleTerminalRows(500f, 20f, 16f))
    }

    @Test
    fun `linhas nunca excedem a altura disponivel`() {
        val first = 22f
        val advance = 16.5f
        for (available in 100..900) {
            val rows = visibleTerminalRows(available.toFloat(), first, advance)
            val height = first + (rows - 1) * advance
            assertTrue("altura $height > $available", height <= available + 0.01f)
        }
    }

    @Test
    fun `altura pequena devolve minimo de linhas`() {
        assertEquals(5, visibleTerminalRows(10f, 20f, 16f))
        assertEquals(3, visibleTerminalRows(10f, 20f, 16f, minRows = 3))
    }

    @Test
    fun `colunas nunca excedem a largura disponivel`() {
        for (available in 100..900) {
            val cell = 18.9f
            val cols = visibleTerminalCols(available.toFloat(), cell)
            assertTrue("largura ${cols * cell} > $available", cols * cell <= available + 0.01f)
        }
    }

    @Test
    fun `largura pequena devolve minimo de colunas`() {
        assertEquals(1, visibleTerminalCols(5f, 19f))
        assertEquals(4, visibleTerminalCols(5f, 19f, minCols = 4))
    }
}
