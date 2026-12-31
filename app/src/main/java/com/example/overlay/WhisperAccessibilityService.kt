package com.example.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional, user-enabled Accessibility Service allowing WhisperKey's floating voice icon
 * to insert dictated text directly into the currently focused input field in any app
 * while the user keeps their preferred keyboard (Gboard, Samsung Keyboard, etc.).
 *
 * Strictly scoped: never reads passwords, never logs content, only touches the active
 * editable field when the user finishes dictating via the floating bubble.
 */
class WhisperAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: WhisperAccessibilityService? = null

        fun isConnected(): Boolean = instance != null

        /**
         * Inserts [text] into the currently focused editable text field across any app.
         * Returns `true` if text was directly inserted or pasted, `false` if no editable
         * input field is active (caller should copy to clipboard as fallback).
         */
        fun insertTextIntoFocusedField(
            context: Context,
            text: String,
            autoSpace: Boolean = true
        ): Boolean {
            val service = instance ?: return false
            val node = service.findFocusedEditableNode() ?: return false
            return try {
                if (node.isPassword) return false

                // Try atomic ACTION_SET_TEXT preserving cursor selection when supported
                val existing = node.text?.toString().orEmpty()
                val isHint = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    node.isShowingHintText
                } else {
                    false
                }
                val currentText = if (isHint) "" else existing

                val rawStart = node.textSelectionStart
                val rawEnd = node.textSelectionEnd
                val start = if (rawStart in 0..currentText.length) rawStart else currentText.length
                val end = if (rawEnd in start..currentText.length) rawEnd else start

                val before = currentText.substring(0, start)
                val after = currentText.substring(end)
                val needsLeadingSpace = autoSpace &&
                    before.isNotEmpty() &&
                    !before.last().isWhitespace() &&
                    text.isNotEmpty() &&
                    text.first().isLetterOrDigit()
                val inserted = if (needsLeadingSpace) " $text" else text
                val updated = before + inserted + after
                val newCursor = before.length + inserted.length

                val setArgs = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
                }
                val setOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)
                if (setOk) {
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                    return true
                }

                // Fallback: copy to clipboard and trigger ACTION_PASTE for rich editors
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("WhisperKey", inserted))
                node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } catch (_: Throwable) {
                false
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No background logging or tracking — nodes are queried strictly on demand when
        // the user finishes a dictation session via the floating bubble.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        val primary = activeRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (primary != null && primary.isEditable) return primary

        // Search interactive windows (helpful on split-screen / foldables / dialogs)
        val windowList = runCatching { windows }.getOrDefault(emptyList())
        for (window in windowList) {
            if (window.root?.packageName == packageName) continue
            val candidate = window.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (candidate != null && candidate.isEditable) return candidate
        }
        return null
    }
}
