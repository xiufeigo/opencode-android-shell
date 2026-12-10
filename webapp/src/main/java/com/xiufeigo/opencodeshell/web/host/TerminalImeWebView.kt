package com.xiufeigo.opencodeshell.web.host

import android.content.Context
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.webkit.WebView

/**
 * Policy for turning Android IME `deleteSurroundingText` calls against an empty
 * terminal proxy field (`value == ""`) into synthetic `KEYCODE_DEL` events.
 *
 * When Rune focuses a terminal, the hidden `<textarea>` holds no text (`value == ""`).
 * Gboard's backspace calls `InputConnection.deleteSurroundingText(1, 0)` (or
 * `deleteSurroundingTextInCodePoints(1, 0)`), which Blink silently drops when there is
 * no text before the cursor. Emitting `KEYCODE_DEL` lets `beforeinput`/`keydown` reach
 * Rune's terminal key dispatcher without interfering with Composer or Pinyin preedit,
 * where `getTextBeforeCursor(1, 0)` is non-empty.
 */
object TerminalBackspacePolicy {
    const val MAX_SYNTHETIC_DEL_EVENTS = 32

    fun syntheticDelCount(
        beforeLength: Int,
        afterLength: Int,
        textBeforeCursor: CharSequence?,
    ): Int {
        if (beforeLength <= 0 || afterLength != 0) return 0
        if (textBeforeCursor == null || textBeforeCursor.isNotEmpty()) return 0
        return beforeLength.coerceAtMost(MAX_SYNTHETIC_DEL_EVENTS)
    }
}

/**
 * WebView wrapper whose [InputConnection] translates backspace on an empty editable
 * target into [KeyEvent.KEYCODE_DEL] events so Android soft-keyboard backspace works
 * inside Rune's empty terminal IME proxy `<textarea>`.
 */
internal class TerminalImeWebView(context: Context) : WebView(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            private fun dispatchEmptyBackspace(beforeLength: Int, afterLength: Int): Boolean? {
                val count = TerminalBackspacePolicy.syntheticDelCount(
                    beforeLength = beforeLength,
                    afterLength = afterLength,
                    textBeforeCursor = getTextBeforeCursor(1, 0),
                )
                if (count <= 0) return null
                repeat(count) {
                    sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                    sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                return dispatchEmptyBackspace(beforeLength, afterLength)
                    ?: super.deleteSurroundingText(beforeLength, afterLength)
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                return dispatchEmptyBackspace(beforeLength, afterLength)
                    ?: super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
            }
        }
    }
}
