package com.example.keyboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SettingsRepository.get(application)
    val settings = repository.state
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy = _busy.asStateFlow()
    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()

    fun dismissMessage() { _message.value = "" }

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repository.update(transform) }
            } catch (_: Exception) {
                _message.value = "Could not save changes. Please try again."
            }
        }
    }

    fun updateAi(transform: (AiSettings) -> AiSettings) = update { it.copy(ai = transform(it.ai)) }

    fun clearTypingData(kind: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (kind) {
                        "learning" -> PersonalRepository.get(getApplication()).clearLearning()
                        "emoji" -> PersonalRepository.get(getApplication()).clearRecents()
                        "clipboard" -> ClipboardRepository.get(getApplication()).clear()
                    }
                }
                _message.value = when (kind) {
                    "learning" -> "Learned words and emoji associations cleared."
                    "emoji" -> "Recent emoji cleared."
                    else -> "Clipboard history and pinned clips cleared."
                }
            } catch (_: Exception) { _message.value = "Could not clear data. Please try again." }
        }
    }

    fun useForVoice(id: String) = update { latest ->
        val backend = latest.ai.backend(id)
        if (backend == null || backend.model.isBlank() || backend.apiKey.isBlank()) latest else latest.copy(
            voiceMode = if (backend.isLiveTranscription) VoiceMode.LIVE else VoiceMode.RECORD,
            ai = latest.ai.copy(preferredId = id, backends = latest.ai.backends.map {
                if (it.id == id) it.copy(enabled = true, acceptsAudio = true) else it
            }),
        )
    }

    fun setDefaultKey(value: String) = update { latest ->
        val key = value.trim()
        latest.copy(defaultApiKey = key, ai = latest.ai.withDefaultKey(latest.defaultApiKey, key))
    }

    fun saveBackend(originalId: String?, draft: AiBackend) = updateAi { latest ->
        if (originalId == null) {
            val id = AiConfigStore.uniqueId(draft.kind, draft.model, latest.backends.mapTo(HashSet()) { it.id })
            latest.copy(backends = latest.backends + draft.copy(id = id),
                preferredId = latest.preferredId.ifBlank { id })
        } else {
            // A removed AI stays removed even if an old editor dialog is open.
            latest.copy(backends = latest.backends.map { old ->
                if (old.id != originalId) old else draft.copy(
                    id = old.id,
                    failures = if (sameConnection(old, draft)) old.failures else 0,
                    parkedUntil = if (sameConnection(old, draft)) old.parkedUntil else 0,
                    lastError = if (sameConnection(old, draft)) old.lastError else "",
                    lastErrorKind = if (sameConnection(old, draft)) old.lastErrorKind else "",
                    lastErrorAt = if (sameConnection(old, draft)) old.lastErrorAt else 0,
                    lastAttemptAt = if (sameConnection(old, draft)) old.lastAttemptAt else 0,
                    lastSuccessAt = if (sameConnection(old, draft)) old.lastSuccessAt else 0,
                    lastLatencyMs = if (sameConnection(old, draft)) old.lastLatencyMs else 0,
                )
            })
        }
    }

    fun move(id: String, delta: Int) = updateAi { latest ->
        val list = latest.backends.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in list.indices) latest else {
            list.add(to, list.removeAt(from))
            latest.copy(backends = list, preferredId = if (to == 0) id else latest.preferredId)
        }
    }

    fun remove(id: String) = updateAi { latest ->
        latest.copy(backends = latest.backends.filterNot { it.id == id },
            preferredId = latest.preferredId.takeUnless { it == id }.orEmpty())
    }

    fun toggle(id: String) = updateAi { latest ->
        latest.copy(backends = latest.backends.map { if (it.id == id) it.copy(enabled = !it.enabled) else it })
    }

    /** A text ping or Live setup handshake, never a microphone transcription. */
    fun test(ids: Set<String>? = null) {
        if (_busy.value.isNotEmpty()) return
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { repository.current().ai }
            val targets = AiFailover.priority(snapshot).filter { ids == null || it.id in ids }
            if (targets.isEmpty()) {
                _message.value = "Add an AI with a model and API key first."
                return@launch
            }
            _busy.value = targets.mapTo(HashSet()) { it.id }
            val lines = mutableListOf<String>()
            try {
                for (backend in targets) {
                    val started = System.currentTimeMillis()
                    val outcome = withContext(Dispatchers.IO) {
                        try {
                            AiOutcome.Success(AiClient.ping(backend), System.currentTimeMillis() - started)
                        } catch (error: Exception) {
                            AiOutcome.Failure((error as? AiCallException)?.kind ?: AiErrorKind.UNKNOWN,
                                error.message ?: "Connection failed", System.currentTimeMillis() - started)
                        }
                    }
                    val result = AiFailover.RunResult(
                        backend = backend.takeIf { outcome is AiOutcome.Success },
                        attempts = listOf(AiAttempt(backend.id, backend.displayName, outcome)),
                    )
                    withContext(Dispatchers.IO) {
                        repository.update { latest -> latest.copy(ai = AiFailover.mergeOutcome(
                            latest.ai, snapshot, result, System.currentTimeMillis(), promoteWinner = false,
                        )) }
                    }
                    lines += when (outcome) {
                        is AiOutcome.Success -> "${backend.displayName}: connected (${outcome.ms} ms)"
                        is AiOutcome.Failure -> "${backend.displayName}: ${outcome.message}"
                    }
                    _busy.value = _busy.value - backend.id
                }
                _message.value = lines.joinToString("\n") + "\nText reply or Live handshake only; microphone transcription was not tested."
            } catch (_: Exception) {
                _message.value = "Could not finish testing. Please try again."
            } finally {
                _busy.value = emptySet()
            }
        }
    }

    private fun sameConnection(a: AiBackend, b: AiBackend) = a.kind == b.kind && a.model == b.model &&
        a.apiKey == b.apiKey && a.baseUrl == b.baseUrl && a.acceptsAudio == b.acceptsAudio
}
