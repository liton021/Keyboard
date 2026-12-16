package com.example.keyboard

/**
 * The failover brain: which AI to ask, what to do when it fails, and what to
 * remember for the next message.
 *
 * Pure decisions only — no network, no Android, no JSON — so the behaviour the
 * user asked for ("if one errors, go to the next, and remember the switch")
 * is covered by [test/keyboard/AiFailoverTest.kt] on the JVM.
 */
internal object AiFailover {

    /** Outcome of one whole message: one winner, or a list of failures. */
    data class RunResult(
        val backend: AiBackend?,
        val text: String = "",
        val attempts: List<AiAttempt> = emptyList(),
        val cancelled: Boolean = false
    ) {
        val succeeded: Boolean get() = backend != null
        val tried: Int get() = attempts.size
        val failures: List<AiAttempt> get() = attempts.filterNot { it.succeeded }

        /**
         * True only when a DIFFERENT AI had to take over. A retry that succeeds
         * on the same AI is not a fallback: the user asked the AI they wanted
         * and it answered, so nothing should say "switched".
         */
        val usedFallback: Boolean
            get() {
                val winner = backend ?: return false
                return attempts.firstOrNull()?.backendId != winner.id
            }
    }

    // region Ordering

    /** Configured backends in the order they should be tried: healthy-first. */
    fun priority(backends: List<AiBackend>, preferredId: String): List<AiBackend> {
        val usable = backends.filter { it.isConfigured }
        if (preferredId.isBlank()) return usable
        val head = usable.firstOrNull { it.id == preferredId } ?: return usable
        return listOf(head) + usable.filterNot { it.id == preferredId }
    }

    fun priority(settings: AiSettings): List<AiBackend> =
        priority(settings.backends, settings.preferredId)

    /** Priority order, narrowed to what could serve a request right now. */
    fun ready(backends: List<AiBackend>, now: Long, needAudio: Boolean): List<AiBackend> =
        backends.filter { it.isUsable(now, needAudio) }

    fun ready(settings: AiSettings, now: Long, needAudio: Boolean): List<AiBackend> =
        ready(priority(settings), now, needAudio)

    /**
     * The chain to try for one message.
     *
     *  - failover off, or only one AI: exactly one attempt;
     *  - otherwise up to [AiSettings.maxAttempts] ready backends, the last
     *    known-good one first;
     *  - if every backend is parked (they all failed recently) we still send
     *    ONE request in the user's own order, so a stale cooldown can never
     *    lock the mic and the user sees a real error instead of silence.
     */
    fun plan(settings: AiSettings, now: Long, needAudio: Boolean): List<AiBackend> {
        val ready = ready(settings, now, needAudio)
        if (ready.isEmpty()) return probe(settings.backends, needAudio)
        if (!settings.failoverEnabled) return ready.take(1)
        return ready.take(settings.maxAttempts.coerceAtLeast(1))
    }

    /** One "let's see if it recovered" candidate, ignoring cooldown. */
    fun probe(backends: List<AiBackend>, needAudio: Boolean): List<AiBackend> =
        backends.filter { it.enabled && it.model.isNotBlank() && it.apiKey.isNotBlank() }
            .filter { !needAudio || it.acceptsAudio }
            .take(1)

    /** Whether the keyboard will retry on another AI when this one fails. */
    fun willFailOver(settings: AiSettings, now: Long, needAudio: Boolean): Boolean =
        settings.failoverEnabled && ready(settings, now, needAudio).size > 1

    // endregion

    // region Running one message

    /**
     * Tries [planned] in order, stopping at the first success.
     *
     * Each AI is asked up to [attemptsPerBackend] times with the SAME recording
     * before the chain moves on, so a one-off network blip does not cost the
     * user their message. Only when an AI has used all of its tries does the
     * next one get the audio; when the last AI is out of tries too, the whole
     * message fails.
     *
     * [call] performs the request (and must never throw — the caller maps its
     * exception to [AiOutcome.Failure]); [isCancelled] is checked before every
     * attempt so a cancelled or stale voice request abandons the chain instead
     * of burning through the user's quota.
     */
    fun run(
        planned: List<AiBackend>,
        attemptsPerBackend: Int = AiSettings.DEFAULT_ATTEMPTS_PER_BACKEND,
        isCancelled: () -> Boolean = { false },
        onAttempt: (AiBackend, Int, Int) -> Unit = { _, _, _ -> },
        call: (AiBackend) -> AiOutcome
    ): RunResult {
        val tries = attemptsPerBackend.coerceAtLeast(1)
        val attempts = mutableListOf<AiAttempt>()
        for ((backendIndex, backend) in planned.withIndex()) {
            for (attemptIndex in 0 until tries) {
                if (isCancelled()) {
                    return RunResult(backend = null, attempts = attempts, cancelled = true)
                }
                onAttempt(backend, backendIndex + 1, attemptIndex + 1)
                val outcome = call(backend)
                attempts += AiAttempt(backend.id, backend.displayName, outcome)
                when (outcome) {
                    is AiOutcome.Success ->
                        return RunResult(backend, outcome.text, attempts, cancelled = false)
                    is AiOutcome.Failure -> {
                        // A cancellation is the user's choice, not a strike: it
                        // ends the chain at once instead of retrying.
                        if (outcome.kind == AiErrorKind.CANCELLED) {
                            return RunResult(backend = null, attempts = attempts, cancelled = true)
                        }
                        if (!outcome.kind.failOver) {
                            return RunResult(backend = null, attempts = attempts, cancelled = false)
                        }
                        // Otherwise this AI earns its retry with the same audio.
                    }
                }
            }
        }
        return RunResult(backend = null, attempts = attempts, cancelled = isCancelled())
    }

    // endregion

    // region Health bookkeeping

    /**
     * Remembers the switch: the backend that answered becomes the new head of
     * the chain, so the NEXT message starts there without another retry.
     */
    fun markSuccess(settings: AiSettings, id: String, now: Long, latencyMs: Long): AiSettings {
        val backends = settings.backends.map { b ->
            if (b.id != id) b else b.copy(
                failures = 0,
                parkedUntil = 0L,
                lastError = "",
                lastErrorKind = "",
                lastErrorAt = 0L,
                lastSuccessAt = now,
                lastAttemptAt = now,
                lastLatencyMs = latencyMs
            )
        }
        return settings.copy(backends = backends, preferredId = id, savedAt = now)
    }

    /** Parks the failing backend for its back-off and hands the crown over. */
    fun markFailure(settings: AiSettings, attempt: AiAttempt, now: Long): AiSettings {
        val failure = attempt.outcome as? AiOutcome.Failure ?: return settings
        // A cancellation is not the backend's fault: no park, no strike.
        if (failure.kind == AiErrorKind.CANCELLED) return settings
        val backends = settings.backends.map { b ->
            if (b.id != attempt.backendId) b else {
                val failures = b.failures + 1
                b.copy(
                    failures = failures,
                    parkedUntil = now + failure.kind.parkMs(settings.cooldownMs, failures),
                    lastError = failure.message.take(200),
                    lastErrorKind = failure.kind.name,
                    lastErrorAt = now,
                    lastAttemptAt = now
                )
            }
        }
        val preferred = if (settings.preferredId == attempt.backendId) {
            ready(backends, now, needAudio = false)
                .firstOrNull { it.id != attempt.backendId }
                ?.id ?: ""
        } else {
            settings.preferredId
        }
        return settings.copy(backends = backends, preferredId = preferred, savedAt = now)
    }

    /**
     * Applies every attempt of a finished message in one write.
     *
     * Retries of the SAME AI are collapsed first: a backend that failed twice
     * is struck down once, so `attemptsPerBackend = 2` does not double the
     * cool-down penalty. The winner is always promoted.
     */
    fun applyOutcome(settings: AiSettings, result: RunResult, now: Long): AiSettings {
        var out = settings
        for (attempt in result.attempts) {
            out = when (val outcome = attempt.outcome) {
                is AiOutcome.Success -> markSuccess(out, attempt.backendId, now, outcome.ms)
                is AiOutcome.Failure ->
                    // Every retry of one AI in this message counts as ONE strike:
                    // the retry exists to survive a blip, not to double a penalty.
                    if (isFirstFailureOf(attempt, result)) markFailure(out, attempt, now) else out
            }
        }
        return out
    }

    /** True when this attempt is the first failure of its backend in the run. */
    private fun isFirstFailureOf(attempt: AiAttempt, result: RunResult): Boolean =
        result.attempts
            .filter { it.backendId == attempt.backendId }
            .firstOrNull { it.outcome is AiOutcome.Failure } === attempt

    /** Apply health to current data without resurrecting removed/edited AIs. */
    fun mergeOutcome(
        latest: AiSettings,
        sent: AiSettings,
        result: RunResult,
        now: Long,
        promoteWinner: Boolean = true,
    ): AiSettings {
        fun unchanged(id: String): Boolean {
            val before = sent.backend(id) ?: return false
            val current = latest.backend(id) ?: return false
            return before.kind == current.kind && before.model == current.model &&
                before.apiKey == current.apiKey && before.baseUrl == current.baseUrl &&
                before.enabled == current.enabled && before.acceptsAudio == current.acceptsAudio
        }
        val attempts = result.attempts.filter { unchanged(it.backendId) }
        if (attempts.isEmpty()) return latest
        val winner = result.backend?.takeIf { unchanged(it.id) }
        val merged = applyOutcome(latest, result.copy(backend = winner, attempts = attempts), now)
        // An explicit user choice made while this request ran wins over health.
        return if (!promoteWinner || latest.preferredId != sent.preferredId) {
            merged.copy(preferredId = latest.preferredId)
        } else merged
    }

    /** "Reset health": forget every failure so all AIs are tried again. */
    fun clearHealth(settings: AiSettings): AiSettings = settings.copy(
        backends = settings.backends.map {
            it.copy(failures = 0, parkedUntil = 0L, lastError = "", lastErrorKind = "", lastErrorAt = 0L)
        }
    )

    /** An edited backend's health is no longer meaningful. */
    fun resetHealthOf(settings: AiSettings, id: String): AiSettings = settings.copy(
        backends = settings.backends.map {
            if (it.id != id) it else it.copy(
                failures = 0, parkedUntil = 0L, lastError = "", lastErrorKind = "", lastErrorAt = 0L
            )
        }
    )

    /**
     * What to tell the user after the chain. One line per AI, with its retry
     * count when it took more than one try; the last error of each AI is the
     * one shown, since that is what finally moved the chain on.
     */
    fun failureText(result: RunResult): String {
        val perBackend = result.attempts.groupBy { it.backendId }
        if (perBackend.isEmpty()) return "No AI replied"
        val lines = perBackend.map { (_, tries) ->
            val last = tries.last()
            val note = if (tries.size > 1) " (${tries.size} tries)" else ""
            "${last.label}$note: ${detail(last)}"
        }
        if (lines.size == 1) return lines.first()
        return "All ${lines.size} AIs failed — " + lines.joinToString("; ")
    }

    private fun detail(attempt: AiAttempt): String = when (val outcome = attempt.outcome) {
        is AiOutcome.Failure ->
            (outcome.message.ifBlank { outcome.kind.userHint }).replace('\n', ' ').take(140)
        is AiOutcome.Success -> "ok"
    }

    /** Shown after a successful fallback, so the switch is not silent. */
    fun fallbackNote(result: RunResult): String? {
        if (!result.usedFallback) return null
        val winner = result.backend ?: return null
        // Only AIs that were actually abandoned are named; the winner's own
        // earlier retries are not a "failure" the user needs to see.
        val failed = result.failures
            .filter { it.backendId != winner.id }
            .groupBy { it.backendId }
            .values
            .joinToString(", ") { tries ->
                val label = tries.first().label
                if (tries.size > 1) "$label ×${tries.size}" else label
            }
        return "Switched to ${winner.displayName} ✓ ($failed failed)"
    }

    /** One line of "who is live" for the toolbar and the settings header. */
    fun statusLine(settings: AiSettings, now: Long, needAudio: Boolean): String {
        val configured = settings.backends.filter { it.isConfigured }
        if (configured.isEmpty()) return "No AI set up"
        if (needAudio && configured.none { it.acceptsAudio }) return "Choose an audio-capable AI"
        val live = ready(settings, now, needAudio).size
        val parked = configured.count { it.isParked(now) }
        if (live == 0) return "All ${configured.size} AIs cooling · retrying soon"
        val base = if (configured.size == 1) "1 AI ✓" else "$live of ${configured.size} AIs ✓"
        val mode = if (settings.failoverEnabled && configured.size > 1) "auto-switch" else "1 AI only"
        val back = if (parked > 0) " · $parked cooling" else ""
        return "$base · $mode$back"
    }

    // endregion
}
