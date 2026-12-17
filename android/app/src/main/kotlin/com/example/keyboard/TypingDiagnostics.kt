package com.example.keyboard

/** Opt-in debug measurements; never collects keys, words, or editor contents. */
internal object TypingDiagnostics {
    @Volatile var enabled = false
    private val keyNanos = mutableListOf<Long>()
    private var editorReads = 0

    @Synchronized fun reset() { keyNanos.clear(); editorReads = 0; enabled = true }
    @Synchronized fun keyCompleted(nanos: Long) { if (enabled) keyNanos.add(nanos) }
    @Synchronized fun editorRead() { if (enabled) editorReads++ }
    @Synchronized fun snapshot(): Pair<List<Long>, Int> = keyNanos.toList() to editorReads
}
