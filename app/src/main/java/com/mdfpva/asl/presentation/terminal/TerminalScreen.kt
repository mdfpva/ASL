package com.mdfpva.asl.presentation.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mdfpva.asl.core.terminal.TerminalCell
import com.mdfpva.asl.core.terminal.TerminalEmulator
import com.mdfpva.asl.core.terminal.TerminalKeys
import com.mdfpva.asl.core.terminal.TerminalPalette
import com.mdfpva.asl.core.terminal.TerminalSelection
import com.mdfpva.asl.core.terminal.TerminalSnapshot
import com.mdfpva.asl.core.terminal.allTerminalSelection
import com.mdfpva.asl.core.terminal.selectedTerminalText
import com.mdfpva.asl.core.terminal.wordSelectionAt
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.core.network.PortForwardRule
import com.mdfpva.asl.presentation.theme.AslTheme
import kotlin.math.floor
import kotlin.math.roundToInt

private val TerminalBackground = Color(TerminalUiColors.BACKGROUND)
private val TerminalForeground = Color(TerminalCell.DEFAULT_FG)
private val SelectionBackground = TerminalUiColors.SELECTION_BG
private val SelectionHandleColor = Color(TerminalUiColors.SELECTION_HANDLE)

@Composable
fun TerminalScreen(
    uiState: TerminalUiState,
    onSend: (String) -> Unit,
    onCtrlC: () -> Unit,
    onTab: () -> Unit,
    onEscape: () -> Unit,
    onResize: (rows: Int, cols: Int) -> Unit,
    onClear: () -> Unit = {},
    onRestart: () -> Unit = {},
    onStartPortForward: (guestPort: Int, hostPort: Int, exposure: PortForwardExposure) -> Unit = { _, _, _ -> },
    onStopPortForward: (id: String) -> Unit = {},
    onClearPortForwardError: () -> Unit = {},
    onSetKeepInBackground: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var ctrlArmed by remember { mutableStateOf(false) }
    var altArmed by remember { mutableStateOf(false) }
    var superArmed by remember { mutableStateOf(false) }
    var inputView by remember { mutableStateOf<TerminalInputView?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var scrollOffset by remember { mutableIntStateOf(0) }
    var manualScale by rememberSaveable { mutableFloatStateOf(1f) }
    var fitWidth by rememberSaveable { mutableStateOf(false) }
    var selection by remember { mutableStateOf<TerminalSelection?>(null) }
    var showPortForwards by rememberSaveable { mutableStateOf(false) }
    var dragBasePoint by remember { mutableStateOf(Offset.Zero) }
    var dragFixedLine by remember { mutableIntStateOf(0) }
    var dragFixedCol by remember { mutableIntStateOf(0) }
    val currentOnSend by rememberUpdatedState(onSend)
    val currentOnResize by rememberUpdatedState(onResize)
    val snapshot = uiState.snapshot

    fun resetModifiers() {
        ctrlArmed = false
        altArmed = false
        superArmed = false
    }

    fun sendModifiedText(raw: String) {
        val encoded = TerminalKeys.encodeText(raw, ctrlArmed, altArmed, superArmed)
        resetModifiers()
        currentOnSend(encoded)
    }

    fun sendModifiedArrow(direction: TerminalKeys.Direction) {
        val encoded = TerminalKeys.arrow(
            direction = direction,
            appCursorKeys = snapshot.appCursorKeys,
            ctrlActive = ctrlArmed,
            altActive = altArmed,
            superActive = superArmed,
        )
        resetModifiers()
        currentOnSend(encoded)
    }

    val paddingPx = with(density) { TERMINAL_PADDING.roundToPx().toFloat() }
    val hasViewport = viewportSize.width > 0 && viewportSize.height > 0
    val contentWidthPx = (viewportSize.width - paddingPx * 2).coerceAtLeast(1f)
    val textMeasurer = rememberTextMeasurer()
    fun terminalStyle(scale: Float) = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = (FONT_SIZE_SP * scale).sp,
        lineHeight = (LINE_HEIGHT_SP * scale).sp,
    )
    val sample = remember { AnnotatedString("M".repeat(FIT_COLUMNS)) }
    fun cellWidth(style: TextStyle): Float {
        val measured = textMeasurer.measure(sample, style = style, softWrap = false)
        return (measured.size.width.toFloat() / FIT_COLUMNS).coerceAtLeast(1f)
    }
    val fontScale = if (fitWidth && hasViewport) {
        remember(contentWidthPx, textMeasurer, density.density, density.fontScale) {
            fitTerminalScale(contentWidthPx) { cellWidth(terminalStyle(it)) }
        }
    } else manualScale
    val currentScale by rememberUpdatedState(fontScale)
    val textStyle = remember(fontScale) { terminalStyle(fontScale) }
    val lineMetrics = remember(textMeasurer, textStyle, density.density, density.fontScale) {
        val single = textMeasurer.measure(AnnotatedString("M"), style = textStyle, softWrap = false)
        val double = textMeasurer.measure(AnnotatedString("M\nM"), style = textStyle, softWrap = false)
        TerminalLineMetrics(
            firstLinePx = single.size.height.toFloat(),
            lineAdvancePx = (double.size.height - single.size.height).toFloat().coerceAtLeast(1f),
            cellWidthPx = cellWidth(textStyle),
        )
    }
    val viewportRows = if (hasViewport) {
        visibleTerminalRows(
            availableHeightPx = viewportSize.height - paddingPx * 2,
            firstLineHeightPx = lineMetrics.firstLinePx,
            lineAdvancePx = lineMetrics.lineAdvancePx,
        ).coerceAtMost(MAX_VIEWPORT_ROWS)
    } else {
        24
    }
    val viewportCols = if (hasViewport) {
        visibleTerminalCols(
            availableWidthPx = viewportSize.width - paddingPx * 2,
            cellWidthPx = lineMetrics.cellWidthPx,
        ).coerceAtMost(MAX_VIEWPORT_COLS)
    } else {
        80
    }
    val totalLines = (if (snapshot.altScreen) 0 else snapshot.history.size) +
        snapshot.screen.size
    val maxScrollOffset = if (snapshot.altScreen) {
        0
    } else {
        (totalLines - viewportRows).coerceAtLeast(0)
    }
    val effectiveOffset = scrollOffset.coerceIn(0, maxScrollOffset)
    val currentMaxScroll by rememberUpdatedState(maxScrollOffset)
    val currentOffset by rememberUpdatedState(effectiveOffset)
    val currentLineAdvance by rememberUpdatedState(lineMetrics.lineAdvancePx)
    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentViewportRows by rememberUpdatedState(viewportRows)
    val currentViewportCols by rememberUpdatedState(viewportCols)
    val currentEffectiveOffset by rememberUpdatedState(effectiveOffset)
    val currentPaddingPx by rememberUpdatedState(paddingPx)
    val currentLineMetrics by rememberUpdatedState(lineMetrics)
    val allLines = (if (snapshot.altScreen) emptyList() else snapshot.history) + snapshot.screen
    val visibleStart: Int
    val visibleEnd: Int
    if (snapshot.altScreen) {
        visibleStart = 0
        visibleEnd = allLines.size
    } else {
        val maxOffset = (allLines.size - viewportRows).coerceAtLeast(0)
        val offset = effectiveOffset.coerceIn(0, maxOffset)
        visibleEnd = allLines.size - offset
        visibleStart = (visibleEnd - viewportRows).coerceAtLeast(0)
    }
    val visibleCount = (visibleEnd - visibleStart).coerceAtLeast(1)
    val topInset = ((lineMetrics.firstLinePx - lineMetrics.lineAdvancePx) / 2f)
        .coerceAtLeast(0f)
    val contentHeightPx = (viewportSize.height - paddingPx * 2).coerceAtLeast(1f)
    val handleTouchPx = with(density) { HANDLE_TOUCH_SIZE.toPx() }

    fun cellAtSelection(position: Offset, offset: Int): Pair<Int, Int>? =
        selectionCellAtPosition(
            position = position,
            paddingPx = currentPaddingPx,
            metrics = currentLineMetrics,
            snapshot = currentSnapshot,
            viewportRows = currentViewportRows,
            viewportCols = currentViewportCols,
            scrollOffset = offset,
        )

    fun extendSelectionTo(cell: Pair<Int, Int>, current: TerminalSelection): TerminalSelection {
        val isBeforeAnchor = cell.first < current.anchorLine ||
            (cell.first == current.anchorLine && cell.second < current.anchorCol)
        val focusCol = if (isBeforeAnchor) cell.second else cell.second + 1
        return current.copy(focusLine = cell.first, focusCol = focusCol)
    }

    fun handlePoint(line: Int, col: Int): Offset? {
        val row = line - visibleStart
        if (row !in 0 until visibleCount) return null
        val x = (col * lineMetrics.cellWidthPx).coerceIn(0f, contentWidthPx)
        val y = (topInset + (row + 0.5f) * lineMetrics.lineAdvancePx)
            .coerceIn(0f, contentHeightPx)
        return Offset(x, y)
    }

    fun boundaryCellAt(point: Offset): Pair<Int, Int> {
        val row = floor((point.y - topInset) / lineMetrics.lineAdvancePx).toInt()
            .coerceIn(0, visibleCount - 1)
        val col = (point.x / lineMetrics.cellWidthPx).roundToInt()
            .coerceIn(0, viewportCols)
        return (visibleStart + row) to col
    }

    val annotated = remember(snapshot, viewportRows, effectiveOffset, selection) {
        buildTerminalText(snapshot, viewportRows, effectiveOffset, selection)
    }

    LaunchedEffect(hasViewport, viewportRows, viewportCols, uiState.isRunning) {
        if (!uiState.isRunning) {
            resetModifiers()
            showPortForwards = false
        } else if (hasViewport) {
            selection = null
            currentOnResize(viewportRows, viewportCols)
        }
    }

    fun cellAt(position: Offset): Pair<Int, Int>? = cellAtPosition(
        position = position,
        paddingPx = currentPaddingPx,
        metrics = currentLineMetrics,
        snapshot = currentSnapshot,
        viewportRows = currentViewportRows,
        viewportCols = currentViewportCols,
        scrollOffset = currentEffectiveOffset,
    )

    fun copySelection() {
        val current = selection ?: return
        val text = selectedTerminalText(snapshot, current)
        if (text.isNotEmpty()) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("terminal", text))
            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
        }
        selection = null
    }

    fun pasteClipboard() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        if (text.isEmpty()) return
        selection = null
        scrollOffset = 0
        sendModifiedText(text)
    }

    fun focusInput(showKeyboard: Boolean) {
        val view = inputView ?: return
        view.requestFocus()
        if (showKeyboard) {
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(view, 0)
        }
    }

    LaunchedEffect(snapshot.altScreen) {
        scrollOffset = 0
        selection = null
    }

    Scaffold(
        modifier = modifier,
        containerColor = TerminalBackground,
    ) { innerPadding ->
        if (showPortForwards) {
            PortForwardDialog(
                rules = uiState.portForwards,
                error = uiState.portForwardError,
                onDismiss = { showPortForwards = false },
                onStart = onStartPortForward,
                onStop = onStopPortForward,
                onClearError = onClearPortForwardError,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(TerminalBackground)
                    .pointerInput(inputView) {
                        detectTapGestures(
                            onTap = {
                                if (selection != null) {
                                    selection = null
                                } else {
                                    focusInput(showKeyboard = true)
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        var active = false
                        detectDragGesturesAfterLongPress(
                            onDragStart = { position ->
                                val cell = cellAt(position)
                                if (cell != null) {
                                    selection = wordSelectionAt(
                                        currentSnapshot,
                                        cell.first,
                                        cell.second,
                                    )
                                    active = selection != null
                                } else {
                                    active = false
                                }
                            },
                            onDrag = { change, _ ->
                                if (active) {
                                    change.consume()
                                    val current = selection ?: return@detectDragGesturesAfterLongPress
                                    val padding = currentPaddingPx
                                    val advance = currentLineAdvance.coerceAtLeast(1f)
                                    val y = change.position.y
                                    var offset = currentEffectiveOffset
                                    if (y < padding + advance * 1.2f) {
                                        offset = (offset + 1).coerceIn(0, currentMaxScroll)
                                        scrollOffset = offset
                                    } else if (y > viewportSize.height - padding - advance * 1.2f) {
                                        offset = (offset - 1).coerceIn(0, currentMaxScroll)
                                        scrollOffset = offset
                                    }
                                    val cell = cellAtSelection(change.position, offset) ?: return@detectDragGesturesAfterLongPress
                                    selection = extendSelectionTo(cell, current)
                                }
                            },
                            onDragEnd = { active = false },
                            onDragCancel = { active = false },
                        )
                    }
                    .pointerInput(Unit) {
                        var accumulated = 0f
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (zoom != 1f) {
                                selection = null
                                val base = if (fitWidth) currentScale else manualScale
                                fitWidth = false
                                manualScale = (base * zoom)
                                    .coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
                            } else if (pan.y != 0f) {
                                accumulated += pan.y
                                val advance = currentLineAdvance.coerceAtLeast(1f)
                                val lines = (accumulated / advance).toInt()
                                if (lines != 0) {
                                    accumulated -= lines * advance
                                    scrollOffset = (currentOffset + lines)
                                        .coerceIn(0, currentMaxScroll)
                                }
                            }
                        }
                    }
                    .onSizeChanged { size -> viewportSize = size }
                    .padding(TERMINAL_PADDING)
                    .clipToBounds(),
            ) {
                Text(
                    text = annotated,
                    style = textStyle,
                    color = TerminalForeground,
                    softWrap = false,
                    modifier = Modifier.fillMaxSize(),
                )

                AndroidView(
                    factory = { ctx ->
                        TerminalInputView(ctx).also { view -> inputView = view }
                    },
                    update = { view ->
                        view.isEnabled = uiState.isRunning
                        view.appCursorKeys = snapshot.appCursorKeys
                        view.onInput = { raw ->
                            scrollOffset = 0
                            selection = null
                            sendModifiedText(raw)
                        }
                    },
                    modifier = Modifier
                        .size(1.dp)
                        .align(Alignment.TopStart),
                )

                if (selection != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .widthIn(max = 320.dp)
                            .background(Color(TerminalUiColors.PANEL).copy(alpha = 0.96f))
                            .padding(4.dp),
                    ) {
                        SpecialKeyButton("Copy", true) { copySelection() }
                        SpecialKeyButton("Select all", true) {
                            selection = allTerminalSelection(currentSnapshot)
                        }
                        SpecialKeyButton("Paste", uiState.isRunning) { pasteClipboard() }
                        SpecialKeyButton("Cancel", true) { selection = null }
                    }
                }

                val normalizedSelection = selection?.normalized()
                if (normalizedSelection != null && selection != null) {
                    val startPoint = handlePoint(
                        normalizedSelection.anchorLine,
                        normalizedSelection.anchorCol,
                    )
                    val endPoint = handlePoint(
                        normalizedSelection.focusLine,
                        normalizedSelection.focusCol,
                    )
                    if (startPoint != null) {
                        SelectionHandle(
                            position = startPoint,
                            touchPx = handleTouchPx,
                            onStart = {
                                dragBasePoint = startPoint
                                dragFixedLine = normalizedSelection.focusLine
                                dragFixedCol = normalizedSelection.focusCol
                            },
                            onDrag = { delta ->
                                val (line, col) = boundaryCellAt(dragBasePoint + delta)
                                selection = TerminalSelection(
                                    anchorLine = line,
                                    anchorCol = col,
                                    focusLine = dragFixedLine,
                                    focusCol = dragFixedCol,
                                )
                            },
                        )
                    }
                    if (endPoint != null) {
                        SelectionHandle(
                            position = endPoint,
                            touchPx = handleTouchPx,
                            onStart = {
                                dragBasePoint = endPoint
                                dragFixedLine = normalizedSelection.anchorLine
                                dragFixedCol = normalizedSelection.anchorCol
                            },
                            onDrag = { delta ->
                                val (line, col) = boundaryCellAt(dragBasePoint + delta)
                                selection = TerminalSelection(
                                    anchorLine = dragFixedLine,
                                    anchorCol = dragFixedCol,
                                    focusLine = line,
                                    focusCol = col,
                                )
                            },
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(TerminalUiColors.PANEL))
                    .padding(vertical = 4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    if (!uiState.isRunning) {
                        SpecialKeyButton("Start session", true) {
                            scrollOffset = 0
                            selection = null
                            onRestart()
                        }
                        Text("Session stopped", color = TerminalForeground)
                        return@Row
                    }
                    SpecialKeyButton("Esc", uiState.isRunning) {
                        resetModifiers()
                        onEscape()
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("Ctrl", uiState.isRunning, active = ctrlArmed) {
                        ctrlArmed = !ctrlArmed
                    }
                    SpecialKeyButton("Alt", uiState.isRunning, active = altArmed) {
                        altArmed = !altArmed
                    }
                    SpecialKeyButton("Super", uiState.isRunning, active = superArmed) {
                        superArmed = !superArmed
                    }
                    SpecialKeyButton("Tab", uiState.isRunning) {
                        sendModifiedText("\t")
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("←", uiState.isRunning) {
                        sendModifiedArrow(TerminalKeys.Direction.LEFT)
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("↑", uiState.isRunning) {
                        sendModifiedArrow(TerminalKeys.Direction.UP)
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("↓", uiState.isRunning) {
                        sendModifiedArrow(TerminalKeys.Direction.DOWN)
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("→", uiState.isRunning) {
                        sendModifiedArrow(TerminalKeys.Direction.RIGHT)
                        focusInput(showKeyboard = false)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    if (!uiState.isRunning) {
                        SpecialKeyButton("Clear", true) {
                            selection = null
                            scrollOffset = 0
                            onClear()
                        }
                        return@Row
                    }
                    SpecialKeyButton("Ctrl+C", uiState.isRunning) {
                        resetModifiers()
                        onCtrlC()
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("Keyboard", uiState.isRunning) {
                        focusInput(showKeyboard = true)
                    }
                    SpecialKeyButton(if (fitWidth) "Reset zoom" else "Fit width", hasViewport, active = fitWidth) {
                        selection = null
                        fitWidth = !fitWidth
                        manualScale = 1f
                    }
                    if (!fitWidth && manualScale != 1f) {
                        SpecialKeyButton("Reset zoom", true) {
                            selection = null
                            manualScale = 1f
                        }
                    }
                    SpecialKeyButton("Clear", true) {
                        resetModifiers()
                        selection = null
                        scrollOffset = 0
                        onClear()
                        focusInput(showKeyboard = false)
                    }
                    SpecialKeyButton("Ports", true) {
                        onClearPortForwardError()
                        showPortForwards = true
                    }
                    SpecialKeyButton(
                        if (uiState.keepInBackground) "Background: On" else "Background: Off",
                        true,
                        active = uiState.keepInBackground,
                    ) {
                        onSetKeepInBackground(!uiState.keepInBackground)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecialKeyButton(
    label: String,
    enabled: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor = if (active) {
        Color(TerminalUiColors.ACTIVE_TEXT)
    } else if (enabled) {
        Color(TerminalUiColors.BUTTON_TEXT)
    } else {
        Color(TerminalUiColors.BUTTON_DISABLED_TEXT)
    }
    val borderColor = when {
        active -> TerminalUiColors.ACTIVE_BORDER
        enabled -> TerminalUiColors.BUTTON_BORDER
        else -> TerminalUiColors.BUTTON_DISABLED_BORDER
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        border = BorderStroke(if (active) 2.dp else 1.dp, Color(borderColor)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color(if (active) TerminalUiColors.ACTIVE_BG else TerminalUiColors.BUTTON_BG),
            contentColor = contentColor,
            disabledContainerColor = Color(TerminalUiColors.BUTTON_BG),
            disabledContentColor = Color(TerminalUiColors.BUTTON_DISABLED_TEXT),
        ),
    ) {
        Text(
            text = label,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

@Composable
private fun SelectionHandle(
    position: Offset,
    touchPx: Float,
    onStart: () -> Unit,
    onDrag: (Offset) -> Unit,
) {
    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .offset {
                IntOffset(
                    (position.x - touchPx / 2f).roundToInt(),
                    (position.y - touchPx / 2f).roundToInt(),
                )
            }
            .size(HANDLE_TOUCH_SIZE)
            .pointerInput(Unit) {
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = {
                        total = Offset.Zero
                        currentOnStart()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        total += dragAmount
                        currentOnDrag(total)
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .size(HANDLE_DOT_SIZE)
                .clip(CircleShape)
                .background(SelectionHandleColor),
        )
    }
}

/**
 * Builds only the visible lines (a window of [viewportRows] lines, shifted
 * [scrollOffset] lines up into scrollback). Rendering only the window prevents
 * the `Text` layout height from changing and making the screen jump when the
 * keyboard opens or new output arrives.
 */
private fun buildTerminalText(
    snapshot: TerminalSnapshot,
    viewportRows: Int,
    scrollOffset: Int,
    selection: TerminalSelection? = null,
): AnnotatedString = buildAnnotatedString {
    val allLines = (if (snapshot.altScreen) emptyList() else snapshot.history) + snapshot.screen
    val screenOffset = allLines.size - snapshot.screen.size
    val start: Int
    val end: Int
    if (snapshot.altScreen) {
        start = 0
        end = allLines.size
    } else {
        val maxOffset = (allLines.size - viewportRows).coerceAtLeast(0)
        val offset = scrollOffset.coerceIn(0, maxOffset)
        end = allLines.size - offset
        start = (end - viewportRows).coerceAtLeast(0)
    }
    val cellLimit = snapshot.screen.firstOrNull()?.size ?: 0
    for (lineIndex in start until end) {
        if (lineIndex > start) append('\n')
        val cells = allLines[lineIndex]
        val isCursorLine = lineIndex == screenOffset + snapshot.cursorRow
        val columns = if (cellLimit > 0) minOf(cells.size, cellLimit) else cells.size
        var col = 0
        while (col < columns) {
            val cell = cells[col]
            val isCursor = snapshot.cursorVisible && isCursorLine && col == snapshot.cursorCol
            val isSelected = !isCursor && selection?.contains(lineIndex, col) == true
            if (!isCursor && !isSelected && cell.fg == null && cell.bg == null && cell.flags == 0) {
                append(cell.ch)
                col++
            } else {
                var fg = cell.fg ?: TerminalCell.DEFAULT_FG
                var bg = cell.bg ?: TerminalCell.DEFAULT_BG
                if (cell.reverse) {
                    val tmp = fg
                    fg = bg
                    bg = tmp
                }
                if ((cell.fg == null || cell.bg == null) &&
                    TerminalPalette.contrastRatio(fg, bg) < 4.5
                ) {
                    fg = TerminalPalette.readableForeground(bg, fg)
                }
                if (isCursor) {
                    val tmp = fg
                    fg = bg
                    bg = tmp
                } else if (isSelected) {
                    bg = SelectionBackground
                    fg = TerminalCell.DEFAULT_FG
                }
                val styleStart = length
                append(cell.ch)
                col++
                // Wide full-screen programs often paint entire rows with one style.
                while (col < columns && !isCursor) {
                    val next = cells[col]
                    if (next.flags != cell.flags || next.fg != cell.fg || next.bg != cell.bg ||
                        (snapshot.cursorVisible && isCursorLine && col == snapshot.cursorCol) ||
                        (selection?.contains(lineIndex, col) == true) != isSelected
                    ) break
                    append(next.ch)
                    col++
                }
                addStyle(
                    SpanStyle(
                        color = Color(fg),
                        background = Color(bg),
                        fontWeight = if (cell.bold) FontWeight.Bold else null,
                        fontStyle = if (cell.italic) FontStyle.Italic else null,
                        textDecoration = if (cell.underline) TextDecoration.Underline else null,
                    ),
                    styleStart,
                    length,
                )
            }
        }
    }
}

/** Converts a position on the terminal screen to (absolute row, column). */
private fun cellAtPosition(
    position: Offset,
    paddingPx: Float,
    metrics: TerminalLineMetrics,
    snapshot: TerminalSnapshot,
    viewportRows: Int,
    viewportCols: Int,
    scrollOffset: Int,
): Pair<Int, Int>? {
    val x = position.x - paddingPx
    val y = position.y - paddingPx
    if (x < 0f || y < 0f) return null
    val allLines = (if (snapshot.altScreen) emptyList() else snapshot.history) + snapshot.screen
    if (allLines.isEmpty()) return null
    val start: Int
    val end: Int
    if (snapshot.altScreen) {
        start = 0
        end = allLines.size
    } else {
        val maxOffset = (allLines.size - viewportRows).coerceAtLeast(0)
        val offset = scrollOffset.coerceIn(0, maxOffset)
        end = allLines.size - offset
        start = (end - viewportRows).coerceAtLeast(0)
    }
    val visibleCount = (end - start).coerceAtLeast(1)
    val topInset = ((metrics.firstLinePx - metrics.lineAdvancePx) / 2f).coerceAtLeast(0f)
    val row = floor((y - topInset) / metrics.lineAdvancePx).toInt()
        .coerceIn(0, visibleCount - 1)
    val col = floor(x / metrics.cellWidthPx).toInt().coerceIn(0, (viewportCols - 1).coerceAtLeast(0))
    val line = (start + row).coerceIn(0, allLines.lastIndex)
    val lineSize = allLines[line].size
    val clampedCol = if (lineSize > 0) col.coerceIn(0, lineSize - 1) else 0
    return line to clampedCol
}

/** Cell under [position] to extend the selection; column is not row-bounded. */
private fun selectionCellAtPosition(
    position: Offset,
    paddingPx: Float,
    metrics: TerminalLineMetrics,
    snapshot: TerminalSnapshot,
    viewportRows: Int,
    viewportCols: Int,
    scrollOffset: Int,
): Pair<Int, Int>? {
    val x = position.x - paddingPx
    val y = position.y - paddingPx
    if (x < 0f || y < 0f) return null
    val allLines = (if (snapshot.altScreen) emptyList() else snapshot.history) + snapshot.screen
    if (allLines.isEmpty()) return null
    val start: Int
    val end: Int
    if (snapshot.altScreen) {
        start = 0
        end = allLines.size
    } else {
        val maxOffset = (allLines.size - viewportRows).coerceAtLeast(0)
        val offset = scrollOffset.coerceIn(0, maxOffset)
        end = allLines.size - offset
        start = (end - viewportRows).coerceAtLeast(0)
    }
    val visibleCount = (end - start).coerceAtLeast(1)
    val topInset = ((metrics.firstLinePx - metrics.lineAdvancePx) / 2f).coerceAtLeast(0f)
    val row = floor((y - topInset) / metrics.lineAdvancePx).toInt()
        .coerceIn(0, visibleCount - 1)
    val col = floor(x / metrics.cellWidthPx).toInt().coerceIn(0, viewportCols)
    val line = (start + row).coerceIn(0, allLines.lastIndex)
    return line to col
}

private val TERMINAL_PADDING = 8.dp
private val HANDLE_TOUCH_SIZE = 30.dp
private val HANDLE_DOT_SIZE = 14.dp
private const val FONT_SIZE_SP = 12f
private const val LINE_HEIGHT_SP = 17f

@Preview(showBackground = true, backgroundColor = 0xFF0B1220)
@Composable
private fun TerminalScreenPreview() {
    val previewSnapshot = remember {
        TerminalEmulator(initialRows = 16, initialCols = 60).feed(
            "Welcome to Alpine Linux 3.25.1\r\n" +
                "alpine:~# uname -a\r\n" +
                "Linux alpine 5.4.274-qgki-g2a1719c964bd #1 SMP PREEMPT aarch64 Linux\r\n" +
                "alpine:~# ",
        )
    }
    AslTheme {
        TerminalScreen(
            uiState = TerminalUiState(snapshot = previewSnapshot),
            onSend = {},
            onCtrlC = {},
            onTab = {},
            onEscape = {},
            onResize = { _, _ -> },
        )
    }
}
