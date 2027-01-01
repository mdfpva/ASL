package com.mdfpva.asl.core.terminal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Binary codec for persisted terminal buffers. */
internal object TerminalSnapshotCodec {
    private const val MAGIC = 0x41534C54 // "ASLT"
    private const val VERSION = 1
    private const val MAX_LINES = 4096
    private const val MAX_COLS = 1024
    private const val MAX_CELLS = 1_000_000
    private const val NULL_COLOR = Int.MIN_VALUE

    fun encode(snapshot: TerminalSnapshot): ByteArray {
        val bytes = ByteArrayOutputStream()
        encode(snapshot, bytes)
        return bytes.toByteArray()
    }

    fun encode(snapshot: TerminalSnapshot, destination: OutputStream) {
        DataOutputStream(destination).let { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            writeLines(out, snapshot.history, snapshot.historyWrapped)
            writeLines(out, snapshot.screen, snapshot.screenWrapped)
            out.writeInt(snapshot.cursorRow)
            out.writeInt(snapshot.cursorCol)
            out.writeBoolean(snapshot.cursorVisible)
            out.writeBoolean(snapshot.appCursorKeys)
            out.writeBoolean(snapshot.altScreen)
        }
    }

    fun decode(bytes: ByteArray): TerminalSnapshot = decode(ByteArrayInputStream(bytes))

    fun decode(source: InputStream): TerminalSnapshot =
        DataInputStream(source).let { input ->
            if (input.readInt() != MAGIC) throw IOException("Invalid terminal snapshot magic")
            if (input.readInt() != VERSION) throw IOException("Unsupported terminal snapshot version")
            var cellBudget = MAX_CELLS
            val (history, historyWrapped) = readLines(input, cellBudget)
            cellBudget -= history.sumOf { it.size }
            val (screen, screenWrapped) = readLines(input, cellBudget)
            val cursorRow = input.readInt()
            val cursorCol = input.readInt()
            val cursorVisible = input.readBoolean()
            val appCursorKeys = input.readBoolean()
            val altScreen = input.readBoolean()
            if (input.read() != -1) throw IOException("Trailing terminal snapshot data")
            TerminalSnapshot(
                history = history,
                screen = screen,
                cursorRow = cursorRow,
                cursorCol = cursorCol,
                cursorVisible = cursorVisible,
                appCursorKeys = appCursorKeys,
                altScreen = altScreen,
                historyWrapped = historyWrapped,
                screenWrapped = screenWrapped,
            )
        }

    private fun writeLines(
        out: DataOutputStream,
        lines: List<List<TerminalCell>>,
        wrapped: List<Boolean>,
    ) {
        out.writeInt(lines.size)
        lines.forEachIndexed { lineIndex, cells ->
            out.writeInt(cells.size)
            out.writeBoolean(wrapped.getOrElse(lineIndex) { false })
            for (cell in cells) {
                out.writeChar(cell.ch.code)
                out.writeInt(cell.fg ?: NULL_COLOR)
                out.writeInt(cell.bg ?: NULL_COLOR)
                out.writeInt(cell.flags)
            }
        }
    }

    private fun readLines(
        input: DataInputStream,
        cellBudget: Int,
    ): Pair<List<List<TerminalCell>>, List<Boolean>> {
        val lineCount = input.readInt()
        if (lineCount !in 0..MAX_LINES) throw IOException("Invalid terminal line count")
        var remainingCells = cellBudget
        val lines = ArrayList<List<TerminalCell>>(lineCount)
        val wrapped = ArrayList<Boolean>(lineCount)
        repeat(lineCount) {
            val cellCount = input.readInt()
            if (cellCount !in 0..MAX_COLS || cellCount > remainingCells) {
                throw IOException("Invalid terminal line width")
            }
            remainingCells -= cellCount
            val isWrapped = input.readBoolean()
            val cells = ArrayList<TerminalCell>(cellCount)
            repeat(cellCount) {
                val ch = input.readChar()
                val fgRaw = input.readInt()
                val bgRaw = input.readInt()
                val flags = input.readInt()
                cells.add(
                    TerminalCell(
                        ch = ch,
                        fg = fgRaw.takeUnless { it == NULL_COLOR },
                        bg = bgRaw.takeUnless { it == NULL_COLOR },
                        flags = flags,
                    ),
                )
            }
            lines.add(cells)
            wrapped.add(isWrapped)
        }
        return lines to wrapped
    }
}
