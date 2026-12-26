package com.mdfpva.asl.presentation.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalMetricsTest {

    @Test
    fun `calculates rows without clipping the last one`() {
        // first=20, advance=16: 30 rows => 20 + 29*16 = 484 <= 500
        assertEquals(30, visibleTerminalRows(500f, 20f, 16f))
    }

    @Test
    fun `rows never exceed the available height`() {
        val first = 22f
        val advance = 16.5f
        for (available in 100..900) {
            val rows = visibleTerminalRows(available.toFloat(), first, advance)
            val height = first + (rows - 1) * advance
            assertTrue("height $height > $available", height <= available + 0.01f)
        }
    }

    @Test
    fun `small height returns the minimum number of rows`() {
        assertEquals(5, visibleTerminalRows(10f, 20f, 16f))
        assertEquals(3, visibleTerminalRows(10f, 20f, 16f, minRows = 3))
    }

    @Test
    fun `columns never exceed the available width`() {
        for (available in 100..900) {
            val cell = 18.9f
            val cols = visibleTerminalCols(available.toFloat(), cell)
            assertTrue("width ${cols * cell} > $available", cols * cell <= available + 0.01f)
        }
    }

    @Test
    fun `small width returns the minimum number of columns`() {
        assertEquals(1, visibleTerminalCols(5f, 19f))
        assertEquals(4, visibleTerminalCols(5f, 19f, minCols = 4))
    }
}
