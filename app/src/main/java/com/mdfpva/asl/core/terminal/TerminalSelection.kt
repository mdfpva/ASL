package com.mdfpva.asl.core.terminal

/**
 * Terminal text selection in absolute buffer coordinates
 * (scrollback + screen). [anchorCol] and [focusCol] are exclusive at the end.
 */
data class TerminalSelection(
    val anchorLine: Int,
    val anchorCol: Int,
    val focusLine: Int,
    val focusCol: Int,
) {
    /** Returns the selection with start <= end. */
    fun normalized(): TerminalSelection =
        if (anchorLine < focusLine || (anchorLine == focusLine && anchorCol <= focusCol)) {
            this
        } else {
            TerminalSelection(focusLine, focusCol, anchorLine, anchorCol)
        }

    fun contains(line: Int, col: Int): Boolean {
        val s = normalized()
        if (line < s.anchorLine || line > s.focusLine) return false
        val start = if (line == s.anchorLine) s.anchorCol else 0
        val end = if (line == s.focusLine) s.focusCol else Int.MAX_VALUE
        return col >= start && col < end
    }
}

/** All visible buffer lines: scrollback (main screen) + screen. */
fun TerminalSnapshot.allTerminalLines(): List<List<TerminalCell>> =
    (if (altScreen) emptyList() else history) + screen

/** Selected text, with trailing spaces removed from each line. */
fun selectedTerminalText(snapshot: TerminalSnapshot, selection: TerminalSelection): String {
    val lines = snapshot.allTerminalLines()
    if (lines.isEmpty()) return ""
    val s = selection.normalized()
    val startLine = s.anchorLine.coerceIn(0, lines.lastIndex)
    val endLine = s.focusLine.coerceIn(0, lines.lastIndex)
    val out = ArrayList<String>(endLine - startLine + 1)
    for (line in startLine..endLine) {
        val cells = lines[line]
        val from = if (line == startLine) s.anchorCol.coerceIn(0, cells.size) else 0
        val to = if (line == endLine) s.focusCol.coerceIn(0, cells.size) else cells.size
        val text = if (to > from) {
            buildString(to - from) {
                for (i in from until to) append(cells[i].ch)
            }.trimEnd()
        } else {
            ""
        }
        out.add(text)
    }
    return out.joinToString("\n")
}

/**
 * Selects the word (a sequence without spaces) at the given position; if the
 * cell is a space, selects that cell.
 */
fun wordSelectionAt(snapshot: TerminalSnapshot, line: Int, col: Int): TerminalSelection? {
    val lines = snapshot.allTerminalLines()
    if (line !in lines.indices) return null
    val cells = lines[line]
    if (cells.isEmpty()) return null
    val c = col.coerceIn(0, cells.size - 1)
    val ch = cells[c].ch
    if (ch == ' ' || ch == '\t') {
        return TerminalSelection(line, c, line, c + 1)
    }
    var start = c
    while (start > 0 && cells[start - 1].ch != ' ' && cells[start - 1].ch != '\t') start--
    var end = c + 1
    while (end < cells.size && cells[end].ch != ' ' && cells[end].ch != '\t') end++
    return TerminalSelection(line, start, line, end)
}

/**
 * Selects the entire terminal buffer (scrollback + screen), trimming trailing
 * blank lines and trailing spaces of the last non-empty line.
 */
fun allTerminalSelection(snapshot: TerminalSnapshot): TerminalSelection? {
    val lines = snapshot.allTerminalLines()
    if (lines.isEmpty()) return null
    val lastLine = lines.indexOfLast { line -> line.any { it.ch != ' ' } }
    if (lastLine < 0) return null
    val lastCells = lines[lastLine]
    val lastCol = lastCells.indexOfLast { it.ch != ' ' } + 1
    return TerminalSelection(0, 0, lastLine, lastCol)
}
