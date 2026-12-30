package com.mdfpva.asl.presentation.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalMetricsTest {
    @Test
    fun `fit width accommodates a wide process table on narrow phones`() {
        for (dp in listOf(280, 320, 360, 412, 640, 1024)) {
            for (density in listOf(1f, 2.625f, 3f)) {
                for (fontScale in listOf(1f, 1.5f, 2f)) {
                    val width = (dp - 16) * density
                    fun cell(scale: Float) = kotlin.math.ceil(
                        7.25f * density * fontScale * scale * FIT_COLUMNS,
                    ) / FIT_COLUMNS
                    val scale = fitTerminalScale(width, ::cell)
                    val cols = visibleTerminalCols(width, cell(scale))
                    assertTrue(scale in MIN_FONT_SCALE..1f)
                    assertTrue(cols >= 120)
                    assertTrue(cols * cell(scale) <= width)
                    if (scale < 1f) assertTrue(visibleTerminalCols(width, cell(scale + 0.001f)) < 120)
                }
            }
        }
    }

    @Test
    fun `fit avoids enlarging wide terminals and respects minimum on tiny windows`() {
        assertEquals(1f, fitTerminalScale(1200f) { 8f * it }, 0f)
        assertEquals(MIN_FONT_SCALE, fitTerminalScale(40f) { 8f * it }, 0f)
    }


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
