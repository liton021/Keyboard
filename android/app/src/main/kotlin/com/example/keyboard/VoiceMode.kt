package com.example.keyboard

internal enum class VoiceMode(val id: String, val label: String) {
    RECORD("record", "Record"),
    LIVE("live", "Live");

    fun accepts(backend: AiBackend): Boolean = backend.isLiveTranscription == (this == LIVE)

    fun filter(settings: AiSettings): AiSettings = settings.copy(backends = settings.backends.filter(::accepts))

    fun plan(settings: AiSettings, now: Long): List<AiBackend> = AiFailover.plan(filter(settings), now, needAudio = true)

    companion object {
        fun fromId(id: String?): VoiceMode = entries.firstOrNull { it.id == id } ?: RECORD
    }
}
