package com.mdfpva.asl.presentation.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.TextAttribute
import android.widget.EditText
import com.mdfpva.asl.core.terminal.TerminalKeys

/**
 * Invisible field that captures soft and hardware keyboard input and sends
 * each key directly to the PTY without retaining visible text or composition.
 *
 * The custom `InputConnection` handles `commitText`/`setComposingText` (with
 * keyboard suggestions) by sending only the newly committed delta, handles `deleteSurroundingText`
 * as backspaces and `sendKeyEvent` for Enter/Esc/arrows/Delete.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class TerminalInputView(context: Context) : EditText(context) {

    var onInput: (String) -> Unit = {}
    var appCursorKeys: Boolean = false

    private val handledKeyDowns = mutableSetOf<Int>()

    init {
        background = null
        setBackgroundColor(Color.TRANSPARENT)
        setTextColor(Color.TRANSPARENT)
        isCursorVisible = false
        setPadding(0, 0, 0, 0)
        isFocusable = true
        isFocusableInTouchMode = true
        setShowSoftInputOnFocus(true)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        // VISIBLE_PASSWORD + NO_SUGGESTIONS disables suggestions, autocorrect,
        // and automatic spaces after punctuation in Gboard while keeping the keyboard.
        inputType = TERMINAL_INPUT_TYPE
        imeOptions = TERMINAL_IME_OPTIONS
        setText("")
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        outAttrs.inputType = TERMINAL_INPUT_TYPE
        outAttrs.imeOptions = TERMINAL_IME_OPTIONS
        outAttrs.initialCapsMode = 0
        return TerminalInputConnection(this, base)
    }

    private companion object {
        const val TERMINAL_INPUT_TYPE = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE
        const val TERMINAL_IME_OPTIONS = EditorInfo.IME_ACTION_NONE or
            EditorInfo.IME_FLAG_NO_ENTER_ACTION or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI
    }

    private fun emit(text: String) {
        if (text.isNotEmpty()) onInput(text)
    }

    /**
     * Converts a physical/IME key to terminal bytes; null if not handled.
     * Physical Ctrl/Alt/Super/Shift are folded into control codes or xterm
     * modifier parameters, matching the behavior of the on-screen key bar.
     */
    fun handleHardwareKey(event: KeyEvent): String? {
        val ctrl = event.isCtrlPressed
        val alt = event.isAltPressed
        val superKey = event.isMetaPressed
        val shift = event.isShiftPressed
        val metaPrefix = alt || superKey
        fun withMeta(sequence: String?): String? = when {
            sequence == null -> null
            metaPrefix -> "\u001b$sequence"
            else -> sequence
        }
        if (ctrl) {
            when (event.keyCode) {
                in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
                    val letter = 'a' + (event.keyCode - KeyEvent.KEYCODE_A)
                    return withMeta(TerminalKeys.ctrlChar(letter))
                }
                KeyEvent.KEYCODE_SPACE -> return withMeta("\u0000")
                KeyEvent.KEYCODE_LEFT_BRACKET -> return withMeta(TerminalKeys.ctrlChar('['))
                KeyEvent.KEYCODE_BACKSLASH -> return withMeta(TerminalKeys.ctrlChar('\\'))
                KeyEvent.KEYCODE_RIGHT_BRACKET -> return withMeta(TerminalKeys.ctrlChar(']'))
            }
        }
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> withMeta(TerminalKeys.backspace())
            KeyEvent.KEYCODE_FORWARD_DEL -> TerminalKeys.tildeKey(
                3,
                ctrlActive = ctrl,
                altActive = alt,
                superActive = superKey,
                shiftActive = shift,
            )
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> withMeta(TerminalKeys.enter())
            KeyEvent.KEYCODE_ESCAPE -> withMeta(TerminalKeys.escape())
            KeyEvent.KEYCODE_TAB -> withMeta(TerminalKeys.tab(shift))
            KeyEvent.KEYCODE_DPAD_UP -> modifiedArrow(TerminalKeys.Direction.UP, event)
            KeyEvent.KEYCODE_DPAD_DOWN -> modifiedArrow(TerminalKeys.Direction.DOWN, event)
            KeyEvent.KEYCODE_DPAD_RIGHT -> modifiedArrow(TerminalKeys.Direction.RIGHT, event)
            KeyEvent.KEYCODE_DPAD_LEFT -> modifiedArrow(TerminalKeys.Direction.LEFT, event)
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_HOME -> TerminalKeys.home(
                appCursorKeys,
                ctrlActive = ctrl,
                altActive = alt,
                superActive = superKey,
                shiftActive = shift,
            )
            KeyEvent.KEYCODE_MOVE_END -> TerminalKeys.end(
                appCursorKeys,
                ctrlActive = ctrl,
                altActive = alt,
                superActive = superKey,
                shiftActive = shift,
            )
            KeyEvent.KEYCODE_PAGE_UP -> TerminalKeys.tildeKey(
                5,
                ctrlActive = ctrl,
                altActive = alt,
                superActive = superKey,
                shiftActive = shift,
            )
            KeyEvent.KEYCODE_PAGE_DOWN -> TerminalKeys.tildeKey(
                6,
                ctrlActive = ctrl,
                altActive = alt,
                superActive = superKey,
                shiftActive = shift,
            )
            KeyEvent.KEYCODE_INSERT -> TerminalKeys.tildeKey(
                2,
                ctrlActive = ctrl,
                altActive = alt,
                superActive = superKey,
                shiftActive = shift,
            )
            else -> {
                val unicode = event.unicodeChar
                if (unicode != 0) {
                    val ch = unicode.toChar()
                    if (ch >= ' ' || ch == '\t') withMeta(ch.toString()) else null
                } else {
                    null
                }
            }
        }
    }

    private fun modifiedArrow(direction: TerminalKeys.Direction, event: KeyEvent): String =
        TerminalKeys.arrow(
            direction = direction,
            appCursorKeys = appCursorKeys,
            ctrlActive = event.isCtrlPressed,
            altActive = event.isAltPressed,
            superActive = event.isMetaPressed,
            shiftActive = event.isShiftPressed,
        )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!isEnabled) return super.dispatchKeyEvent(event)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                val text = handleHardwareKey(event)
                if (text != null) {
                    emit(text)
                    handledKeyDowns.add(event.keyCode)
                    return true
                }
            }
            KeyEvent.ACTION_UP -> {
                if (handledKeyDowns.remove(event.keyCode)) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private class TerminalInputConnection(
        private val view: TerminalInputView,
        target: InputConnection,
    ) : InputConnectionWrapper(target, true) {

        private var composing = ""

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val incoming = text?.toString().orEmpty()
            if (incoming.isEmpty()) return true
            val target = TerminalKeys.normalizeNewlines(incoming)
            val previous = composing
            composing = ""
            if (previous.isEmpty()) {
                view.emit(target)
            } else {
                view.emit(transition(previous, target))
            }
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val next = text?.toString().orEmpty()
            val previous = composing
            composing = next
            val payload = transition(previous, next)
            if (payload.isNotEmpty()) view.emit(payload)
            return true
        }

        override fun finishComposingText(): Boolean {
            composing = ""
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            if (beforeLength > 0) {
                val count = beforeLength.coerceAtMost(MAX_DELETE)
                if (composing.isNotEmpty()) {
                    composing = composing.dropLast(count.coerceAtMost(composing.length))
                }
                view.emit(TerminalKeys.backspace().repeat(count))
            }
            if (afterLength > 0) {
                view.emit(TerminalKeys.delete().repeat(afterLength.coerceAtMost(MAX_DELETE)))
            }
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
            deleteSurroundingText(beforeLength, afterLength)

        override fun sendKeyEvent(event: KeyEvent?): Boolean {
            if (event != null && event.action == KeyEvent.ACTION_DOWN) {
                view.handleHardwareKey(event)?.let {
                    view.emit(it)
                    return true
                }
            }
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean {
            view.emit(TerminalKeys.enter())
            return true
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean = true

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = ""

        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""

        override fun getSelectedText(flags: Int): CharSequence = ""

        override fun getCursorCapsMode(reqModes: Int): Int = 0

        override fun setSelection(start: Int, end: Int): Boolean = true

        override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean = false

        override fun replaceText(
            start: Int,
            end: Int,
            text: CharSequence,
            newCursorPosition: Int,
            textAttribute: TextAttribute?,
        ): Boolean = commitText(text, newCursorPosition)

        override fun closeConnection() {
            composing = ""
            super.closeConnection()
        }

        /** Sends the delta between the previous and new composing text. */
        private fun transition(previous: String, next: String): String {
            if (previous == next) return ""
            val common = commonPrefixLength(previous, next)
            val remove = previous.length - common
            val suffix = next.substring(common)
            return TerminalKeys.backspace().repeat(remove) + suffix
        }

        private fun commonPrefixLength(a: String, b: String): Int {
            val max = minOf(a.length, b.length)
            var i = 0
            while (i < max && a[i] == b[i]) i++
            return i
        }

        private companion object {
            const val MAX_DELETE = 64
        }
    }
}
