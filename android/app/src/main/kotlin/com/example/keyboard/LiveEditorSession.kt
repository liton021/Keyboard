package com.example.keyboard

/**
 * Shows an in-progress Live transcript directly in the active editor as
 * composing text. Updates replace only this session's span, so speech appears
 * where the cursor is instead of staying in the keyboard toolbar. If an editor
 * rejects composing, [supported] becomes false and callers keep the old
 * toolbar-preview fallback until the final transcript is committed.
 */
internal class LiveEditorSession {
    var displayedText: String = ""
        private set
    var composing: Boolean = false
        private set
    var supported: Boolean = true
        private set

    /** Replace the live span with [fullText] (cumulative final transcript + interim). */
    fun update(fullText: String, editor: ComposingEditor): Boolean {
        if (!supported) return false
        if (fullText.isEmpty()) return true
        if (composing && fullText == displayedText) return true
        if (!editor.setComposing(fullText)) {
            // A field that never accepted composing keeps the toolbar fallback.
            // If a span is already visible, leave it composing so Cancel/finish
            // can still replace or remove exactly that text.
            if (!composing) supported = false
            return false
        }
        displayedText = fullText
        composing = true
        return true
    }

    /**
     * Commit [finalText] in place of the interim span. Returns false when no
     * composing span was inserted, so the caller can insert the final text
     * through the normal path.
     */
    fun commitFinal(finalText: String, editor: ComposingEditor): Boolean {
        if (!composing || finalText.isEmpty()) return false
        if (editor.commit(finalText)) {
            displayedText = finalText
            composing = false
            return true
        }
        if (editor.setComposing(finalText)) {
            editor.finishComposing()
            displayedText = finalText
            composing = false
            return true
        }
        return false
    }

    /** Keep the visible words in the editor when the keyboard/editor closes. */
    fun keep(editor: ComposingEditor) {
        if (composing) editor.finishComposing()
        composing = false
    }

    /** Explicit Cancel removes only the text inserted by this Live session. */
    fun discard(editor: ComposingEditor) {
        if (composing) {
            if (!editor.setComposing("")) editor.commit("")
            editor.finishComposing()
        }
        displayedText = ""
        composing = false
    }

    fun reset() {
        displayedText = ""
        composing = false
        supported = true
    }
}
