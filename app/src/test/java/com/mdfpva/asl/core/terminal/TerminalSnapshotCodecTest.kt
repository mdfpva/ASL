package com.mdfpva.asl.core.terminal

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TerminalSnapshotCodecTest {

    @Test
    fun `round trips cells colors flags wrapped lines and cursor`() {
        val snapshot = TerminalSnapshot(
            history = listOf(
                listOf(
                    TerminalCell('h', fg = 0xFFFF7B72.toInt(), bg = TerminalPalette.DEFAULT_BG, flags = TerminalCell.FLAG_BOLD),
                    TerminalCell('i', flags = TerminalCell.FLAG_UNDERLINE),
                ),
            ),
            screen = listOf(
                listOf(TerminalCell('x', fg = 0xFF79C0FF.toInt())),
                listOf(TerminalCell('y', flags = TerminalCell.FLAG_REVERSE)),
            ),
            cursorRow = 1,
            cursorCol = 1,
            cursorVisible = true,
            appCursorKeys = true,
            altScreen = false,
            historyWrapped = listOf(true),
            screenWrapped = listOf(false, true),
        )

        val decoded = TerminalSnapshotCodec.decode(TerminalSnapshotCodec.encode(snapshot))

        assertEquals(snapshot, decoded)
    }

    @Test
    fun `rejects corrupt or trailing data`() {
        assertThrows(IOException::class.java) {
            TerminalSnapshotCodec.decode(byteArrayOf(1, 2, 3))
        }
        val encoded = TerminalSnapshotCodec.encode(
            TerminalSnapshot(
                history = emptyList(),
                screen = emptyList(),
                cursorRow = 0,
                cursorCol = 0,
                cursorVisible = true,
                appCursorKeys = false,
                altScreen = false,
            ),
        )
        assertThrows(IOException::class.java) {
            TerminalSnapshotCodec.decode(encoded + byteArrayOf(0))
        }
    }

    @Test
    fun `decoded cells without colors keep null defaults`() {
        val snapshot = TerminalSnapshot(
            history = emptyList(),
            screen = listOf(listOf(TerminalCell('a'))),
            cursorRow = 0,
            cursorCol = 1,
            cursorVisible = true,
            appCursorKeys = false,
            altScreen = false,
        )
        val decoded = TerminalSnapshotCodec.decode(TerminalSnapshotCodec.encode(snapshot))
        assertNull(decoded.screen[0][0].fg)
        assertNull(decoded.screen[0][0].bg)
    }
}
