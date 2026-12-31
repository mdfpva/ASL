package com.mdfpva.asl.core.terminal

import java.util.ArrayDeque

/** Terminal screen cell. Colors are ARGB; `null` means the default color. */
data class TerminalCell(
    val ch: Char = ' ',
    val fg: Int? = null,
    val bg: Int? = null,
    val flags: Int = 0,
) {
    val bold: Boolean get() = flags and FLAG_BOLD != 0
    val underline: Boolean get() = flags and FLAG_UNDERLINE != 0
    val reverse: Boolean get() = flags and FLAG_REVERSE != 0
    val italic: Boolean get() = flags and FLAG_ITALIC != 0
    val dim: Boolean get() = flags and FLAG_DIM != 0

    companion object {
        const val FLAG_BOLD = 1
        const val FLAG_UNDERLINE = 2
        const val FLAG_REVERSE = 4
        const val FLAG_ITALIC = 8
        const val FLAG_DIM = 16
        const val DEFAULT_FG = TerminalPalette.DEFAULT_FG
        const val DEFAULT_BG = TerminalPalette.DEFAULT_BG
    }
}

/**
 * Immutable snapshot of terminal state for UI rendering.
 * [history] contains scrollback lines (main screen); [screen] contains the
 * currently visible lines.
 */
data class TerminalSnapshot(
    val history: List<List<TerminalCell>>,
    val screen: List<List<TerminalCell>>,
    val cursorRow: Int,
    val cursorCol: Int,
    val cursorVisible: Boolean,
    val appCursorKeys: Boolean,
    val altScreen: Boolean,
    val historyWrapped: List<Boolean> = emptyList(),
    val screenWrapped: List<Boolean> = emptyList(),
) {
    /** Plain text (without styles) for tests/diagnostics. */
    fun plainText(): String {
        val lines = (if (altScreen) emptyList() else history) + screen
        val text = lines.map { line ->
            val end = line.indexOfLast { it.ch != ' ' }.let { if (it < 0) 0 else it + 1 }
            buildString(end) { for (i in 0 until end) append(line[i].ch) }
        }
        val trimmed = text.dropLastWhile { it.isEmpty() }
        return trimmed.joinToString("\n")
    }
}

/** Scrollback line with an indicator for whether it continues on the next line (soft wrap). */
private data class HistoryLine(
    val cells: List<TerminalCell>,
    val wrapped: Boolean,
)

/**
 * Minimal but functional VT100/xterm terminal emulator:
 * cursor grid, scrollback, alternate screen (`?1049h/l`), scroll regions,
 * line/screen editing, and SGR (16/256/truecolor, bold, underline, italic,
 * reverse video). Sufficient for a shell, `apt`, `nano`, `vim`, and `htop`.
 */
class TerminalEmulator(
    initialRows: Int = 24,
    initialCols: Int = 80,
    private val maxScrollback: Int = 2000,
) {
    private var rows: Int = initialRows.coerceAtLeast(1)
    private var cols: Int = initialCols.coerceAtLeast(1)

    private var mainGrid: Array<Array<TerminalCell>> = newGrid()
    private var altGrid: Array<Array<TerminalCell>> = newGrid()
    private var altActive = false

    private val grid: Array<Array<TerminalCell>>
        get() = if (altActive) altGrid else mainGrid

    private val history = ArrayDeque<HistoryLine>()
    private var mainWrapped: BooleanArray = BooleanArray(rows)
    private var altWrapped: BooleanArray = BooleanArray(rows)

    private val activeWrapped: BooleanArray
        get() = if (altActive) altWrapped else mainWrapped

    private var cursorRow = 0
    private var cursorCol = 0
    private var wrapPending = false
    private var cursorVisible = true
    private var appCursorKeys = false
    private var lastPrinted = ' '

    private var scrollTop = 0
    private var scrollBottom = rows - 1

    private var savedRow = 0
    private var savedCol = 0
    private var altReturnRow = 0
    private var altReturnCol = 0
    private var historyCleared = false

    // Current SGR state.
    private var currentFg: Int? = null
    private var currentBg: Int? = null
    private var currentFlags = 0

    private enum class State {
        NONE, ESC, ESC_CHARSET, CSI, OSC, OSC_ESC, STR, STR_ESC,
    }

    private var state = State.NONE
    private val csiBuffer = StringBuilder()

    @Synchronized
    fun feed(text: CharSequence): TerminalSnapshot {
        for (ch in text) consume(ch)
        return snapshot()
    }

    @Synchronized
    fun snapshot(): TerminalSnapshot {
        val lines = if (altActive) altGrid else mainGrid
        val wrapped = if (altActive) altWrapped else mainWrapped
        return TerminalSnapshot(
            history = if (altActive) emptyList() else history.map { it.cells },
            screen = lines.map { it.toList() },
            cursorRow = cursorRow.coerceIn(0, rows - 1),
            cursorCol = cursorCol.coerceIn(0, cols - 1),
            cursorVisible = cursorVisible,
            appCursorKeys = appCursorKeys,
            altScreen = altActive,
            historyWrapped = if (altActive) emptyList() else history.map { it.wrapped },
            screenWrapped = wrapped.toList(),
        )
    }

    /**
     * Snapshot of the persistent main buffer, even while an alternate screen
     * (for example vim or less) is active. Used to restore the terminal after
     * the process or app is recreated.
     */
    @Synchronized
    fun persistableSnapshot(): TerminalSnapshot {
        val cursorR = if (altActive) altReturnRow else cursorRow
        val cursorC = if (altActive) altReturnCol else cursorCol
        return TerminalSnapshot(
            history = history.map { it.cells },
            screen = mainGrid.map { it.toList() },
            cursorRow = cursorR.coerceIn(0, rows - 1),
            cursorCol = cursorC.coerceIn(0, cols - 1),
            cursorVisible = true,
            appCursorKeys = appCursorKeys,
            altScreen = false,
            historyWrapped = history.map { it.wrapped },
            screenWrapped = mainWrapped.toList(),
        )
    }

    /**
     * Restores a previously saved main buffer. The saved dimensions are
     * adopted; callers that have a concrete viewport should resize afterwards.
     */
    @Synchronized
    fun restore(saved: TerminalSnapshot) {
        val savedScreen = saved.screen.ifEmpty { listOf(emptyList()) }
        val savedRows = savedScreen.size
        val savedCols = (savedScreen.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
        fun lineToArray(cells: List<TerminalCell>): Array<TerminalCell> =
            Array(savedCols) { index ->
                if (index < cells.size) cells[index] else TerminalCell()
            }

        rows = savedRows
        cols = savedCols
        mainGrid = Array(savedRows) { index -> lineToArray(savedScreen[index]) }
        mainWrapped = BooleanArray(savedRows) { index ->
            saved.screenWrapped.getOrElse(index) { false }
        }
        altGrid = newGrid()
        altWrapped = BooleanArray(savedRows)
        altActive = false
        history.clear()
        saved.history.forEachIndexed { index, cells ->
            history.addLast(
                HistoryLine(
                    lineToArray(cells).toList(),
                    saved.historyWrapped.getOrElse(index) { false },
                ),
            )
        }
        while (history.size > maxScrollback) history.removeFirst()
        cursorRow = saved.cursorRow.coerceIn(0, rows - 1)
        cursorCol = saved.cursorCol.coerceIn(0, cols - 1)
        cursorVisible = saved.cursorVisible
        appCursorKeys = saved.appCursorKeys
        savedRow = 0
        savedCol = 0
        altReturnRow = 0
        altReturnCol = 0
        wrapPending = false
        scrollTop = 0
        scrollBottom = rows - 1
        resetStyle()
        state = State.NONE
        csiBuffer.setLength(0)
        historyCleared = false
    }

    /** Restore scrollback for a fresh PTY. A live background shell never goes through here. */
    @Synchronized
    internal fun restoreForNewShell(saved: TerminalSnapshot, newRows: Int, newCols: Int) {
        restore(saved)
        val lastText = mainGrid.indexOfLast { row -> row.any { it.ch != ' ' } }
        // The prompt's final space can be the only cell on a wrapped row.
        if (lastText <= cursorRow && cursorVisible && !mainWrapped[cursorRow]) {
            removeIdlePrompt()
        }
        // Keep pending input as text only. Never replay it into the new shell.
        cursorRow = maxOf(cursorRow, mainGrid.indexOfLast { row -> row.any { it.ch != ' ' } })
        cursorCol = 0
        val continuation = if (cursorRow > 0) mainWrapped[cursorRow - 1] else history.peekLast()?.wrapped == true
        if (continuation || mainGrid[cursorRow].any { it.ch != ' ' }) lineFeed()
        resize(newRows, newCols)
    }

    private fun removeIdlePrompt() {
        // Inspect complete logical lines, including a prompt split across scrollback.
        val scrollback = history.toList()
        fun wrapped(index: Int) = if (index < scrollback.size) scrollback[index].wrapped
            else mainWrapped[index - scrollback.size]
        fun startOf(end: Int): Int {
            var start = end
            while (start > 0 && wrapped(start - 1)) start--
            return start
        }
        fun text(start: Int, end: Int) = buildString {
            for (i in start..end) {
                if (i < scrollback.size) scrollback[i].cells.forEach { append(it.ch) }
                else mainGrid[i - scrollback.size].forEach { append(it.ch) }
            }
        }.trimEnd(' ')

        val end = scrollback.size + cursorRow
        var start = startOf(end)
        val prompt = text(start, end)
        if (!IDLE_PROMPT.matches(prompt)) return
        val offset = (end - start) * cols + cursorCol
        // The cursor stays in the last cell when the trailing space fills a row.
        if (offset != prompt.length + 1 && !(cursorCol == cols - 1 && offset == prompt.length)) return

        // Older versions appended another empty prompt on every reopen.
        while (start > 0) {
            val previous = startOf(start - 1)
            if (text(previous, start - 1) != prompt) break
            start = previous
        }
        while (history.size > start) history.removeLast()
        val firstRow = (start - scrollback.size).coerceAtLeast(0)
        for (row in firstRow..cursorRow) {
            mainGrid[row] = blankRow()
            mainWrapped[row] = false
        }
        cursorRow = firstRow
    }

    /** Clears the screen and scrollback without stopping the shell process. */
    @Synchronized
    fun clear(keepPrompt: Boolean = false): TerminalSnapshot {
        // Never send Enter or Ctrl+L to the PTY: a foreground program could
        // interpret it as input. Preserve the active shell line locally.
        val line = mainGrid[cursorRow]
        val col = cursorCol
        val retain = keepPrompt && !altActive && cursorVisible &&
            (1 until col).any { line[it].ch == ' ' && line[it - 1].ch in "#$%❯" }
        reset()
        if (retain) {
            mainGrid[0] = line
            cursorTo(0, col)
        }
        return snapshot()
    }

    /**
     * Returns true once after the emulator buffer was cleared by ESC c or
     * CSI 3J, so the active runtime can also remove persisted history.
     */
    @Synchronized
    fun takeHistoryCleared(): Boolean {
        val cleared = historyCleared
        historyCleared = false
        return cleared
    }

    @Synchronized
    fun resize(newRows: Int, newCols: Int) {
        val r = newRows.coerceAtLeast(1)
        val c = newCols.coerceAtLeast(1)
        if (r == rows && c == cols) return
        val oldRows = rows
        if (c != cols) {
            if (altActive) {
                val mainPos = reflowMain(
                    newCols = c,
                    targetRows = r,
                    cursorAbsRow = history.size + altReturnRow.coerceIn(0, rows - 1),
                    cursorCol = altReturnCol,
                )
                altReturnRow = mainPos.first
                altReturnCol = mainPos.second
                altGrid = resizeSimple(altGrid, r, c)
                altWrapped = BooleanArray(r)
                cursorRow = cursorRow.coerceIn(0, r - 1)
                cursorCol = cursorCol.coerceIn(0, c - 1)
            } else {
                val pos = reflowMain(
                    newCols = c,
                    targetRows = r,
                    cursorAbsRow = history.size + cursorRow.coerceIn(0, rows - 1),
                    cursorCol = cursorCol,
                )
                cursorRow = pos.first
                cursorCol = pos.second
                altGrid = resizeSimple(altGrid, r, c)
                altWrapped = BooleanArray(r)
            }
        } else {
            val delta = r - oldRows
            if (altActive) {
                cursorRow = resizeAltForeground(r, c, oldRows, delta)
                altReturnRow = resizeMainBackground(r, c, oldRows, delta, altReturnRow)
            } else {
                cursorRow = resizeMainForeground(r, c, oldRows, delta)
                altGrid = resizeSimple(altGrid, r, c)
                altWrapped = resizeWrappedSimple(altWrapped, r)
            }
        }
        rows = r
        cols = c
        cursorRow = cursorRow.coerceIn(0, rows - 1)
        cursorCol = cursorCol.coerceIn(0, cols - 1)
        altReturnRow = altReturnRow.coerceIn(0, rows - 1)
        altReturnCol = altReturnCol.coerceIn(0, cols - 1)
        scrollTop = 0
        scrollBottom = rows - 1
        wrapPending = false
    }

    /**
     * Reflows the main screen (scrollback + grid) to [newCols] columns.
     * Soft-wrapped lines are joined and split again at the new width; lines
     * ending in a newline remain separate. The grid has [targetRows] lines and
     * the cursor ([cursorAbsRow] in scrollback + grid, [cursorCol]) remains visible.
     *
     * @return (cursor row in the new grid, cursor column)
     */
    private fun reflowMain(
        newCols: Int,
        targetRows: Int,
        cursorAbsRow: Int,
        cursorCol: Int,
    ): Pair<Int, Int> {
        val oldHistorySize = history.size
        val logicalLines = ArrayList<ArrayList<TerminalCell>>()
        var currentLine = ArrayList<TerminalCell>()
        var cursorLogicalLine = 0
        var cursorOffsetInLine = 0

        fun finishLine() {
            if (currentLine.isEmpty()) currentLine.add(TerminalCell())
            logicalLines.add(currentLine)
            currentLine = ArrayList()
        }

        fun processRow(cells: List<TerminalCell>, softWrapped: Boolean, physicalRow: Int) {
            val isCursor = physicalRow == cursorAbsRow
            val clampedCursorCol = cursorCol.coerceIn(0, (cells.size - 1).coerceAtLeast(0))
            if (isCursor) {
                cursorLogicalLine = logicalLines.size
                cursorOffsetInLine = currentLine.size + clampedCursorCol
            }
            if (softWrapped) {
                for (cell in cells) currentLine.add(cell)
            } else {
                var end = cells.size
                while (end > 0) {
                    val cell = cells[end - 1]
                    if (cell.ch == ' ' && cell.fg == null && cell.bg == null && cell.flags == 0) {
                        end--
                    } else {
                        break
                    }
                }
                if (isCursor) end = maxOf(end, clampedCursorCol + 1)
                for (i in 0 until end.coerceAtMost(cells.size)) currentLine.add(cells[i])
                finishLine()
            }
        }

        var physical = 0
        for (line in history) {
            processRow(line.cells, line.wrapped, physical)
            physical++
        }
        mainGrid.forEachIndexed { rowIdx, row ->
            processRow(row.asList(), mainWrapped[rowIdx], oldHistorySize + rowIdx)
        }
        if (currentLine.isNotEmpty()) finishLine()
        if (logicalLines.isEmpty()) logicalLines.add(ArrayList())

        val newRows = ArrayList<Array<TerminalCell>>()
        val newWrapped = ArrayList<Boolean>()
        var newCursorRow = 0
        var newCursorCol = 0
        logicalLines.forEachIndexed { lineIndex, line ->
            val chunks = ((line.size + newCols - 1) / newCols).coerceAtLeast(1)
            val startPhysical = newRows.size
            for (chunk in 0 until chunks) {
                val row = Array(newCols) { TerminalCell() }
                val from = chunk * newCols
                val to = minOf(line.size, from + newCols)
                for (i in from until to) row[i - from] = line[i]
                newRows.add(row)
                newWrapped.add(chunk < chunks - 1)
            }
            if (lineIndex == cursorLogicalLine) {
                val off = cursorOffsetInLine.coerceAtLeast(0)
                val chunkIndex = (off / newCols).coerceAtMost(chunks - 1)
                newCursorRow = startPhysical + chunkIndex
                newCursorCol = (off % newCols).coerceIn(0, newCols - 1)
            }
        }

        val totalNew = newRows.size
        // Discard unused rows below the cursor before moving its line into history.
        var start = (totalNew - targetRows).coerceAtLeast(0)
        val emptyCell = TerminalCell()
        while (start > newCursorRow && newRows[start + targetRows - 1].all { it == emptyCell }) {
            start--
        }
        history.clear()
        for (i in 0 until start) {
            history.addLast(HistoryLine(newRows[i].toList(), newWrapped[i]))
            while (history.size > maxScrollback) history.removeFirst()
        }
        mainGrid = Array(targetRows) { idx ->
            val src = start + idx
            if (src < totalNew) newRows[src] else blankRowOf(newCols)
        }
        mainWrapped = BooleanArray(targetRows) { idx ->
            val src = start + idx
            src < totalNew && newWrapped[src]
        }
        val cursorInGrid = (newCursorRow - start).coerceIn(0, targetRows - 1)
        return cursorInGrid to newCursorCol.coerceIn(0, newCols - 1)
    }

    /**
     * Resizes the active main screen while preserving the cursor line:
     * when shrinking (e.g. the keyboard opens), top lines move to scrollback
     * instead of losing the bottom lines; when growing, lines are restored from
     * scrollback while keeping the cursor at the same relative position.
     */
    private fun resizeMainForeground(r: Int, c: Int, oldRows: Int, delta: Int): Int {
        var cursor = cursorRow
        when {
            delta < 0 -> {
                val shift = (cursor - (r - 1)).coerceAtLeast(0)
                for (i in 0 until shift) pushHistory(mainGrid[i], mainWrapped[i])
                val newGrid = Array(r) { row ->
                    val src = row + shift
                    if (src < oldRows) resizeRow(mainGrid[src], c) else blankRowOf(c)
                }
                val newWrapped = BooleanArray(r) { row ->
                    val src = row + shift
                    src < oldRows && mainWrapped[src]
                }
                mainGrid = newGrid
                mainWrapped = newWrapped
                cursor -= shift
            }
            delta > 0 -> {
                val pulled = takeHistory(delta)
                val pullCount = pulled.size
                val newGrid = Array(r) { row ->
                    when {
                        row < pullCount -> resizeRow(pulled[row].cells.toTypedArray(), c)
                        row < oldRows + pullCount -> resizeRow(mainGrid[row - pullCount], c)
                        else -> blankRowOf(c)
                    }
                }
                val newWrapped = BooleanArray(r) { row ->
                    when {
                        row < pullCount -> pulled[row].wrapped
                        row < oldRows + pullCount -> mainWrapped[row - pullCount]
                        else -> false
                    }
                }
                mainGrid = newGrid
                mainWrapped = newWrapped
                cursor += pullCount
            }
            else -> {
                mainGrid = Array(r) { row -> resizeRow(mainGrid[row], c) }
                mainWrapped = resizeWrappedSimple(mainWrapped, r)
            }
        }
        return cursor
    }

    private fun resizeAltForeground(r: Int, c: Int, oldRows: Int, delta: Int): Int {
        var cursor = cursorRow
        when {
            delta < 0 -> {
                val shift = (cursor - (r - 1)).coerceAtLeast(0)
                altGrid = Array(r) { row ->
                    val src = row + shift
                    if (src < oldRows) resizeRow(altGrid[src], c) else blankRowOf(c)
                }
                altWrapped = BooleanArray(r) { row ->
                    val src = row + shift
                    src < oldRows && altWrapped[src]
                }
                cursor -= shift
            }
            delta > 0 -> {
                altGrid = Array(r) { row ->
                    if (row < oldRows) resizeRow(altGrid[row], c) else blankRowOf(c)
                }
                altWrapped = resizeWrappedSimple(altWrapped, r)
            }
            else -> {
                altGrid = Array(r) { row -> resizeRow(altGrid[row], c) }
                altWrapped = resizeWrappedSimple(altWrapped, r)
            }
        }
        return cursor
    }

    private fun resizeMainBackground(
        r: Int,
        c: Int,
        oldRows: Int,
        delta: Int,
        cursorMain: Int,
    ): Int {
        var cursor = cursorMain
        when {
            delta < 0 -> {
                val shift = (cursor - (r - 1)).coerceAtLeast(0)
                for (i in 0 until shift) pushHistory(mainGrid[i], mainWrapped[i])
                val newGrid = Array(r) { row ->
                    val src = row + shift
                    if (src < oldRows) resizeRow(mainGrid[src], c) else blankRowOf(c)
                }
                val newWrapped = BooleanArray(r) { row ->
                    val src = row + shift
                    src < oldRows && mainWrapped[src]
                }
                mainGrid = newGrid
                mainWrapped = newWrapped
                cursor -= shift
            }
            delta > 0 -> {
                val pulled = takeHistory(delta)
                val pullCount = pulled.size
                val newGrid = Array(r) { row ->
                    when {
                        row < pullCount -> resizeRow(pulled[row].cells.toTypedArray(), c)
                        row < oldRows + pullCount -> resizeRow(mainGrid[row - pullCount], c)
                        else -> blankRowOf(c)
                    }
                }
                val newWrapped = BooleanArray(r) { row ->
                    when {
                        row < pullCount -> pulled[row].wrapped
                        row < oldRows + pullCount -> mainWrapped[row - pullCount]
                        else -> false
                    }
                }
                mainGrid = newGrid
                mainWrapped = newWrapped
                cursor += pullCount
            }
            else -> {
                mainGrid = Array(r) { row -> resizeRow(mainGrid[row], c) }
                mainWrapped = resizeWrappedSimple(mainWrapped, r)
            }
        }
        return cursor
    }

    private fun resizeSimple(
        old: Array<Array<TerminalCell>>,
        r: Int,
        c: Int,
    ): Array<Array<TerminalCell>> = Array(r) { row ->
        if (row < old.size) resizeRow(old[row], c) else blankRowOf(c)
    }

    private fun resizeWrappedSimple(old: BooleanArray, r: Int): BooleanArray =
        BooleanArray(r) { row -> row < old.size && old[row] }

    private fun resizeRow(row: Array<TerminalCell>, newCols: Int): Array<TerminalCell> =
        Array(newCols) { col -> if (col < row.size) row[col] else TerminalCell() }

    private fun blankRowOf(length: Int): Array<TerminalCell> = Array(length) { TerminalCell() }

    private fun pushHistory(row: Array<TerminalCell>, softWrapped: Boolean = false) {
        history.addLast(HistoryLine(row.toList(), softWrapped))
        while (history.size > maxScrollback) history.removeFirst()
    }

    private fun takeHistory(count: Int): List<HistoryLine> {
        val n = count.coerceAtMost(history.size)
        if (n <= 0) return emptyList()
        val taken = ArrayList<HistoryLine>(n)
        repeat(n) { taken.add(history.removeLast()) }
        taken.reverse()
        return taken
    }

    private fun newGrid(): Array<Array<TerminalCell>> =
        Array(rows) { Array(cols) { TerminalCell() } }

    private fun blankCell(ch: Char = ' '): TerminalCell =
        TerminalCell(ch, currentFg, currentBg, currentFlags)

    private fun blankRow(): Array<TerminalCell> = Array(cols) { blankCell() }

    private fun consume(ch: Char) {
        when (state) {
            State.NONE -> consumeNormal(ch)
            State.ESC -> consumeEscape(ch)
            State.ESC_CHARSET -> state = State.NONE
            State.CSI -> consumeCsi(ch)
            State.OSC -> when (ch) {
                '\u0007' -> state = State.NONE
                ESC -> state = State.OSC_ESC
                else -> Unit
            }
            State.OSC_ESC -> state = if (ch == '\\') State.NONE else State.OSC
            State.STR -> if (ch == ESC) state = State.STR_ESC
            State.STR_ESC -> state = if (ch == '\\') State.NONE else State.STR
        }
    }

    private fun consumeNormal(ch: Char) {
        when (ch) {
            ESC -> state = State.ESC
            '\r' -> {
                cursorCol = 0
                wrapPending = false
            }
            '\n' -> {
                cursorCol = 0
                wrapPending = false
                lineFeed()
            }
            '\b' -> {
                if (cursorCol > 0) cursorCol--
                wrapPending = false
            }
            '\t' -> {
                val nextStop = (((cursorCol / TAB_WIDTH) + 1) * TAB_WIDTH)
                    .coerceAtMost(cols - 1)
                while (cursorCol < nextStop) putChar(' ')
            }
            '\u0007', '\u000e', '\u000f' -> Unit
            else -> if (ch >= ' ' && ch != '\u007f') putChar(ch)
        }
    }

    private fun consumeEscape(ch: Char) {
        state = State.NONE
        when (ch) {
            '[' -> {
                csiBuffer.setLength(0)
                state = State.CSI
            }
            ']' -> state = State.OSC
            'P', '^', '_' -> state = State.STR
            '(', ')', '*', '+', '-', '.', '/', '#', '%' -> state = State.ESC_CHARSET
            '7' -> saveCursor()
            '8' -> restoreCursor()
            'D' -> {
                wrapPending = false
                lineFeed()
            }
            'E' -> {
                cursorCol = 0
                wrapPending = false
                lineFeed()
            }
            'M' -> {
                wrapPending = false
                reverseIndex()
            }
            'c' -> reset()
            ESC -> state = State.ESC
            else -> Unit
        }
    }

    private fun consumeCsi(ch: Char) {
        when {
            ch == ESC -> state = State.ESC
            ch == '\u0007' -> state = State.NONE
            ch == '\n' -> {
                state = State.NONE
                cursorCol = 0
                lineFeed()
            }
            ch == '\r' -> {
                state = State.NONE
                cursorCol = 0
                wrapPending = false
            }
            ch == '\b' -> {
                state = State.NONE
                if (cursorCol > 0) cursorCol--
            }
            ch in '0'..'9' || ch == ';' || ch == '?' || ch == '>' || ch == '<' ||
                ch == '=' || ch == '!' || ch == ':' || ch == '"' || ch == '$' ||
                ch == ' ' || ch == '\'' -> {
                if (csiBuffer.length < MAX_CSI_LENGTH) csiBuffer.append(ch)
            }
            ch in '@'..'~' -> {
                handleCsi(csiBuffer.toString(), ch)
                state = State.NONE
            }
            ch in ' '..'/' -> {
                if (csiBuffer.length < MAX_CSI_LENGTH) csiBuffer.append(ch)
            }
            else -> state = State.NONE
        }
    }

    private fun handleCsi(raw: String, finalChar: Char) {
        val private = raw.startsWith("?") || raw.startsWith(">") || raw.startsWith("<") || raw.startsWith("=")
        val body = raw.trimStart('?', '>', '<', '=', '!')
        val parts = if (body.isEmpty()) emptyList() else body.split(';')
        fun param(index: Int, default: Int): Int =
            parts.getOrNull(index)?.substringBefore(':')?.toIntOrNull()?.takeIf { it > 0 } ?: default

        when (finalChar) {
            'A' -> moveCursor(-param(0, 1), 0)
            'B' -> moveCursor(param(0, 1), 0)
            'C' -> moveCursor(0, param(0, 1))
            'D' -> moveCursor(0, -param(0, 1))
            'E' -> {
                moveCursor(param(0, 1), 0)
                cursorCol = 0
            }
            'F' -> {
                moveCursor(-param(0, 1), 0)
                cursorCol = 0
            }
            'G', '`' -> moveCursor(0, param(0, 1) - 1 - cursorCol)
            'd' -> cursorTo(param(0, 1) - 1, cursorCol)
            'H', 'f' -> cursorTo(param(0, 1) - 1, param(1, 1) - 1)
            'J' -> eraseDisplay(param(0, 0))
            'K' -> eraseLine(param(0, 0))
            'L' -> if (cursorRow in scrollTop..scrollBottom) scrollDown(cursorRow, scrollBottom, param(0, 1))
            'M' -> if (cursorRow in scrollTop..scrollBottom) scrollUp(cursorRow, scrollBottom, param(0, 1))
            '@' -> insertChars(param(0, 1))
            'P' -> deleteChars(param(0, 1))
            'X' -> eraseChars(param(0, 1))
            'S' -> scrollUp(scrollTop, scrollBottom, param(0, 1))
            'T' -> scrollDown(scrollTop, scrollBottom, param(0, 1))
            'b' -> repeat(param(0, 1)) { putChar(lastPrinted) }
            'm' -> applySgr(parts)
            'r' -> {
                val top = param(0, 1)
                val bottom = param(1, rows).coerceAtMost(rows)
                if (top in 1..rows && bottom in top..rows) {
                    scrollTop = top - 1
                    scrollBottom = bottom - 1
                    cursorTo(0, 0)
                }
            }
            's' -> saveCursor()
            'u' -> restoreCursor()
            'h', 'l' -> if (private) {
                val enable = finalChar == 'h'
                for (p in parts) {
                    when (p.toIntOrNull()) {
                        1 -> appCursorKeys = enable
                        25 -> cursorVisible = enable
                        47, 1047, 1049 -> if (enable) enterAlt() else exitAlt()
                    }
                }
            }
            else -> Unit
        }
    }

    private fun applySgr(parts: List<String>) {
        if (parts.isEmpty()) {
            resetStyle()
            return
        }
        var i = 0
        while (i < parts.size) {
            val token = parts[i]
            if (':' in token) {
                applyColonColor(token)
                i++
                continue
            }
            when (val code = token.toIntOrNull() ?: 0) {
                0 -> resetStyle()
                1 -> currentFlags = currentFlags or TerminalCell.FLAG_BOLD
                2 -> currentFlags = currentFlags or TerminalCell.FLAG_DIM
                3 -> currentFlags = currentFlags or TerminalCell.FLAG_ITALIC
                4 -> currentFlags = currentFlags or TerminalCell.FLAG_UNDERLINE
                7 -> currentFlags = currentFlags or TerminalCell.FLAG_REVERSE
                22 -> currentFlags = currentFlags and (TerminalCell.FLAG_BOLD or TerminalCell.FLAG_DIM).inv()
                23 -> currentFlags = currentFlags and TerminalCell.FLAG_ITALIC.inv()
                24 -> currentFlags = currentFlags and TerminalCell.FLAG_UNDERLINE.inv()
                27 -> currentFlags = currentFlags and TerminalCell.FLAG_REVERSE.inv()
                in 30..37 -> currentFg = TerminalPalette.ANSI[code - 30]
                in 40..47 -> currentBg = TerminalPalette.ANSI[code - 40]
                in 90..97 -> currentFg = TerminalPalette.ANSI[code - 90 + 8]
                in 100..107 -> currentBg = TerminalPalette.ANSI[code - 100 + 8]
                39 -> currentFg = null
                49 -> currentBg = null
                38, 48 -> {
                    val mode = parts.getOrNull(i + 1)?.toIntOrNull()
                    when (mode) {
                        5 -> {
                            val index = parts.getOrNull(i + 2)?.toIntOrNull() ?: 0
                            setColor(code == 38, TerminalPalette.ansi(index))
                            i += 2
                        }
                        2 -> {
                            val r = parts.getOrNull(i + 2)?.toIntOrNull() ?: 0
                            val g = parts.getOrNull(i + 3)?.toIntOrNull() ?: 0
                            val b = parts.getOrNull(i + 4)?.toIntOrNull() ?: 0
                            setColor(code == 38, argb(r, g, b))
                            i += 4
                        }
                    }
                }
            }
            i++
        }
    }

    private fun applyColonColor(token: String) {
        val bits = token.split(':')
        val kind = bits.getOrNull(0)?.toIntOrNull() ?: return
        if (kind != 38 && kind != 48) return
        val isFg = kind == 38
        val mode = bits.getOrNull(1)?.toIntOrNull() ?: return
        when (mode) {
            5 -> {
                val index = bits.getOrNull(2)?.toIntOrNull() ?: return
                setColor(isFg, TerminalPalette.ansi(index))
            }
            2 -> {
                // 38:2[:color space]:r:g:b
                val offset = if (bits.size >= 6) 3 else 2
                val r = bits.getOrNull(offset)?.toIntOrNull() ?: 0
                val g = bits.getOrNull(offset + 1)?.toIntOrNull() ?: 0
                val b = bits.getOrNull(offset + 2)?.toIntOrNull() ?: 0
                setColor(isFg, argb(r, g, b))
            }
        }
    }

    private fun setColor(isFg: Boolean, color: Int) {
        if (isFg) currentFg = color else currentBg = color
    }

    private fun resetStyle() {
        currentFg = null
        currentBg = null
        currentFlags = 0
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun putChar(ch: Char) {
        if (wrapPending) {
            activeWrapped[cursorRow] = true
            cursorCol = 0
            wrapPending = false
            lineFeed()
        }
        activeWrapped[cursorRow] = false
        grid[cursorRow][cursorCol] = TerminalCell(ch, currentFg, currentBg, currentFlags)
        lastPrinted = ch
        if (cursorCol < cols - 1) {
            cursorCol++
        } else {
            wrapPending = true
        }
    }

    private fun lineFeed() {
        if (cursorRow == scrollBottom) {
            scrollUp(scrollTop, scrollBottom, 1)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        if (cursorRow == scrollTop) {
            scrollDown(scrollTop, scrollBottom, 1)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun scrollUp(top: Int, bottom: Int, count: Int) {
        if (top !in 0 until rows || bottom !in top until rows) return
        val g = grid
        val w = activeWrapped
        val n = count.coerceIn(1, bottom - top + 1)
        repeat(n) {
            val removed = g[top]
            val removedWrapped = w[top]
            if (top == 0 && !altActive) {
                pushHistory(removed, removedWrapped)
            }
            for (r in top until bottom) {
                g[r] = g[r + 1]
                w[r] = w[r + 1]
            }
            g[bottom] = blankRow()
            w[bottom] = false
        }
    }

    private fun scrollDown(top: Int, bottom: Int, count: Int) {
        if (top !in 0 until rows || bottom !in top until rows) return
        val g = grid
        val w = activeWrapped
        val n = count.coerceIn(1, bottom - top + 1)
        repeat(n) {
            for (r in bottom downTo top + 1) {
                g[r] = g[r - 1]
                w[r] = w[r - 1]
            }
            g[top] = blankRow()
            w[top] = false
        }
    }

    private fun moveCursor(deltaRow: Int, deltaCol: Int) {
        cursorTo(cursorRow + deltaRow, cursorCol + deltaCol)
    }

    private fun cursorTo(row: Int, col: Int) {
        cursorRow = row.coerceIn(0, rows - 1)
        cursorCol = col.coerceIn(0, cols - 1)
        wrapPending = false
    }

    private fun saveCursor() {
        savedRow = cursorRow
        savedCol = cursorCol
    }

    private fun restoreCursor() {
        cursorTo(savedRow, savedCol)
    }

    private fun enterAlt() {
        if (altActive) return
        altReturnRow = cursorRow
        altReturnCol = cursorCol
        altActive = true
        altGrid = newGrid()
        altWrapped = BooleanArray(rows)
        cursorTo(0, 0)
        scrollTop = 0
        scrollBottom = rows - 1
    }

    private fun exitAlt() {
        if (!altActive) return
        altActive = false
        cursorTo(altReturnRow, altReturnCol)
        scrollTop = 0
        scrollBottom = rows - 1
    }

    private fun eraseLine(mode: Int) {
        val row = grid[cursorRow]
        when (mode) {
            0 -> for (c in cursorCol until cols) row[c] = blankCell()
            1 -> for (c in 0..cursorCol.coerceAtMost(cols - 1)) row[c] = blankCell()
            2 -> for (c in 0 until cols) row[c] = blankCell()
        }
        activeWrapped[cursorRow] = false
        wrapPending = false
    }

    private fun eraseDisplay(mode: Int) {
        when (mode) {
            0 -> {
                eraseLine(0)
                for (r in cursorRow + 1 until rows) {
                    val row = grid[r]
                    for (c in 0 until cols) row[c] = blankCell()
                }
            }
            1 -> {
                for (r in 0 until cursorRow) {
                    val row = grid[r]
                    for (c in 0 until cols) row[c] = blankCell()
                }
                eraseLine(1)
            }
            2 -> {
                for (r in 0 until rows) {
                    val row = grid[r]
                    for (c in 0 until cols) row[c] = blankCell()
                }
            }
            3 -> {
                if (!altActive) {
                    history.clear()
                    historyCleared = true
                }
            }
        }
    }

    private fun insertChars(count: Int) {
        val row = grid[cursorRow]
        val n = count.coerceIn(1, cols - cursorCol)
        for (c in cols - 1 downTo cursorCol + n) row[c] = row[c - n]
        for (c in cursorCol until cursorCol + n) row[c] = blankCell()
        wrapPending = false
    }

    private fun deleteChars(count: Int) {
        val row = grid[cursorRow]
        val n = count.coerceIn(1, cols - cursorCol)
        for (c in cursorCol until cols - n) row[c] = row[c + n]
        for (c in cols - n until cols) row[c] = blankCell()
        wrapPending = false
    }

    private fun eraseChars(count: Int) {
        val row = grid[cursorRow]
        val end = (cursorCol + count.coerceAtLeast(1)).coerceAtMost(cols)
        for (c in cursorCol until end) row[c] = blankCell()
        wrapPending = false
    }

    private fun reset() {
        mainGrid = newGrid()
        altGrid = newGrid()
        mainWrapped = BooleanArray(rows)
        altWrapped = BooleanArray(rows)
        altActive = false
        history.clear()
        cursorTo(0, 0)
        scrollTop = 0
        scrollBottom = rows - 1
        cursorVisible = true
        appCursorKeys = false
        resetStyle()
        state = State.NONE
        csiBuffer.setLength(0)
        historyCleared = true
    }

    private companion object {
        val IDLE_PROMPT = Regex("""(?:root@)?[a-zA-Z0-9._-]+:[~/][^#$]*[#$]""")
        const val ESC = '\u001b'
        const val TAB_WIDTH = 8
        const val MAX_CSI_LENGTH = 64

    }
}
