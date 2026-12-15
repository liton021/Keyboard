package com.example.keyboard

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * The keyboard's own AI screen: the user's keys, the models to try and the
 * failover rules. Launched from the keyboard (tap the gear, or hold the mic).
 *
 * Being native and living in the SAME package (and process) as the IME, what
 * is saved here is exactly what the keyboard reads — no Flutter bridge in
 * between. Everything goes through [AiConfigStore], which mirrors the same
 * document into Flutter's preferences for the app.
 *
 * The layout follows the app's design language: one flat surface, hairline
 * rules, text buttons, and a single filled action. Nothing is a floating card
 * inside another card.
 */
class AiSettingsActivity : Activity() {

    private val rows = mutableListOf<Row>()
    private var settings = AiSettings.EMPTY
    /** The key that was stored when this screen opened (see [save]). */
    private var loadedDefaultKey = ""

    private lateinit var keyEdit: EditText
    private lateinit var modelEdit: EditText
    private lateinit var addKeyEdit: EditText
    private lateinit var baseUrlEdit: EditText
    private lateinit var kindButton: Button
    private lateinit var listContainer: LinearLayout
    private lateinit var failoverCheck: CheckBox
    private lateinit var attemptsButton: Button
    private lateinit var retriesButton: Button
    private lateinit var cooldownButton: Button
    private lateinit var statusText: TextView
    private lateinit var testAllButton: Button
    private var newKind = AiKind.GEMINI

    private var dark = false
    private val palette get() = if (dark) Palette.dark else Palette.light
    private val fgColor get() = palette.keyText
    private val subColor get() = palette.superColor
    private val cardColor get() = palette.key

    /** One AI in the chain, with the widgets that render it. */
    private inner class Row(var backend: AiBackend) {
        val title = TextView(this@AiSettingsActivity)
        val detail = TextView(this@AiSettingsActivity)
        val health = TextView(this@AiSettingsActivity)
        val star = Button(this@AiSettingsActivity).apply { text = "First" }
        val up = Button(this@AiSettingsActivity).apply { text = "Up" }
        val test = Button(this@AiSettingsActivity).apply { text = "Test" }
        val remove = Button(this@AiSettingsActivity).apply { text = "Remove" }
        var busy = false

        fun render() {
            val isPreferred = backend.id == settings.preferredId
            title.text = buildString {
                append(backend.displayName)
                if (!backend.enabled) append("  · skipped")
            }
            title.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            title.textSize = 15f
            title.setTextColor(if (backend.enabled) fgColor else subColor)
            detail.text = "${backend.kind.label} · ${backend.model}"
            detail.textSize = 12.5f
            detail.setTextColor(subColor)
            val parked = backend.parkRemainingMs(System.currentTimeMillis())
            health.text = when {
                parked > 0 ->
                    "Cooling down ${fmtShort(parked)} · ${readable(backend.lastErrorKind)}"
                backend.lastError.isNotBlank() && backend.failures > 0 ->
                    "${backend.failures}× ${readable(backend.lastErrorKind)} — ${backend.lastError.take(80)}"
                else -> backend.healthLine
            }
            health.textSize = 12.5f
            health.setTextColor(
                when {
                    parked > 0 -> palette.warn
                    backend.failures > 0 -> palette.bad
                    backend.lastSuccessAt > 0L -> palette.good
                    else -> subColor
                }
            )
            star.text = if (isPreferred) "★ First" else "Make first"
            up.visibility = if (rows.indexOf(this) > 0) View.VISIBLE else View.INVISIBLE
        }

        private fun readable(kind: String): String =
            kind.lowercase().replace('_', ' ').ifBlank { "error" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        settings = try {
            AiConfigStore.load(this)
        } catch (t: Throwable) {
            Log.e(TAG, "AI settings load failed", t)
            AiSettings.EMPTY.normalized()
        }
        loadedDefaultKey = settings.backends.firstOrNull { it.apiKey.isNotBlank() }?.apiKey.orEmpty()
        settings.backends.forEach { rows.add(Row(it)) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }

        root.addView(
            TextView(this).apply {
                text = "Voice input"
                textSize = 24f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setTextColor(fgColor)
            }
        )
        root.addView(spaced(4))
        root.addView(
            TextView(this).apply {
                text = "Add more than one AI and the keyboard switches on its own: " +
                    "an error is retried on the same AI, then the recording moves down " +
                    "the chain. Whoever works is asked first next time."
                textSize = 13f
                setTextColor(subColor)
                setLineSpacing(0f, 1.3f)
            }
        )
        root.addView(spaced(20))

        // ---- chain ----------------------------------------------------------
        root.addView(label("The chain"))
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer)
        root.addView(spaced(10))
        root.addView(
            textButton("Reset health — retry cooling AIs") {
                settings = AiFailover.clearHealth(currentSettings())
                rows.forEach { row ->
                    row.backend = settings.backend(row.backend.id) ?: row.backend
                }
                rows.forEach { it.render() }
                showStatus("Health cleared — press Save to apply")
            }
        )
        root.addView(spaced(22))

        // ---- add ------------------------------------------------------------
        root.addView(label("Add an AI"))
        root.addView(spaced(8))
        kindButton = Button(this).apply {
            isAllCaps = false
            textSize = 13f
            text = newKind.label
            setTextColor(fgColor)
            setBackgroundColor(cardColor)
            setOnClickListener {
                newKind = if (newKind == AiKind.GEMINI) AiKind.OPENAI_COMPATIBLE else AiKind.GEMINI
                text = newKind.label
                modelEdit.hint = modelHint()
                baseUrlEdit.hint = newKind.defaultBaseUrl
                addKeyEdit.hint = hintForKey()
            }
        }
        modelEdit = editText(modelHint())
        root.addView(rowOf(kindButton to 1f, modelEdit to 2f))
        root.addView(spaced(8))
        addKeyEdit = secretEditText("API key (blank = default key)")
        root.addView(addKeyEdit)
        root.addView(spaced(8))
        baseUrlEdit = editText("Base URL (optional)")
        root.addView(baseUrlEdit)
        root.addView(spaced(10))
        root.addView(
            secondaryButton("+ Add to the chain") { addBackend() }
        )
        root.addView(spaced(22))

        // ---- default key ----------------------------------------------------
        root.addView(label("Default API key"))
        root.addView(spaced(2))
        root.addView(
            TextView(this).apply {
                text = "Used by AIs whose own key is blank, and by AIs still " +
                    "holding the previous default."
                textSize = 12.5f
                setTextColor(subColor)
            }
        )
        root.addView(spaced(6))
        keyEdit = secretEditText(hintForKey())
        keyEdit.setText(loadedDefaultKey)
        root.addView(keyEdit)
        root.addView(spaced(22))

        // ---- failover -------------------------------------------------------
        root.addView(label("When an AI fails"))
        failoverCheck = CheckBox(this).apply {
            text = "Switch to the next AI automatically"
            textSize = 13.5f
            setTextColor(fgColor)
            isChecked = settings.failoverEnabled
        }
        root.addView(failoverCheck)
        root.addView(spaced(4))
        root.addView(
            TextView(this).apply {
                text = "An error is retried on the same AI, then the recording " +
                    "moves down the chain. If the last AI fails too, the message " +
                    "is not sent."
                textSize = 12.5f
                setTextColor(subColor)
                setLineSpacing(0f, 1.25f)
            }
        )
        root.addView(spaced(10))
        attemptsButton = Button(this).apply {
            isAllCaps = false
            textSize = 12.5f
            setTextColor(fgColor)
            setBackgroundColor(cardColor)
            setOnClickListener {
                settings = settings.copy(
                    maxAttempts = (settings.maxAttempts % AiSettings.MAX_ATTEMPTS_LIMIT) + 1
                )
                syncHeader()
            }
        }
        retriesButton = Button(this).apply {
            isAllCaps = false
            textSize = 12.5f
            setTextColor(fgColor)
            setBackgroundColor(cardColor)
            setOnClickListener {
                settings = settings.copy(
                    attemptsPerBackend = (settings.attemptsPerBackend % AiSettings.MAX_ATTEMPTS_PER_BACKEND_LIMIT) + 1
                )
                syncHeader()
            }
        }
        cooldownButton = Button(this).apply {
            isAllCaps = false
            textSize = 12.5f
            setTextColor(fgColor)
            setBackgroundColor(cardColor)
            setOnClickListener {
                val at = COOLDOWNS.indexOfFirst { it == settings.cooldownMs }
                settings = settings.copy(
                    cooldownMs = COOLDOWNS[if (at < 0) 1 else (at + 1) % COOLDOWNS.size]
                )
                syncHeader()
            }
        }
        // Captions above the controls: "2× per AI" alone does not say what it
        // counts, and the three buttons in a row looked like one control.
        root.addView(captioned("Tries per AI", "Tap to change", retriesButton))
        root.addView(spaced(6))
        root.addView(captioned("AIs to try at most", "Tap to change", attemptsButton))
        root.addView(spaced(6))
        root.addView(captioned("Cool down a failing AI", "Tap to change", cooldownButton))
        root.addView(spaced(20))

        statusText = TextView(this).apply {
            textSize = 12.5f
            setTextColor(subColor)
            visibility = View.GONE
        }
        root.addView(statusText)
        root.addView(spaced(8))

        testAllButton = Button(this).apply {
            text = "Test all"
            isAllCaps = false
            textSize = 14f
            setTextColor(fgColor)
            setBackgroundColor(cardColor)
            setOnClickListener { testAll() }
        }
        val saveButton = Button(this).apply {
            text = "Save"
            isAllCaps = false
            textSize = 14f
            setTextColor(palette.onAccent)
            setBackgroundColor(palette.accent)
            setOnClickListener { save() }
        }
        root.addView(rowOf(testAllButton to 1f, saveButton to 1f))

        setContentView(
            ScrollView(this).apply {
                addView(
                    root,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        )
        rebuildRows()
        syncHeader()
    }

    // region the chain list

    private fun syncRows() {
        rows.clear()
        settings.backends.forEach { rows.add(Row(it)) }
        rebuildRows()
        syncHeader()
    }

    private fun rebuildRows() {
        listContainer.removeAllViews()
        if (rows.isEmpty()) {
            listContainer.addView(
                TextView(this).apply {
                    text = "Nothing in the chain yet — add one below. An AI that " +
                        "fails is skipped for a while, so the next message goes " +
                        "straight to a working one."
                    textSize = 12.5f
                    setTextColor(subColor)
                }
            )
            return
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                listContainer.addView(
                    View(this).apply {
                        setBackgroundColor(palette.toolbarLine)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
                        )
                    }
                )
            }
            listContainer.addView(buildRowView(row))
        }
        rows.forEach { it.render() }
    }

    private fun buildRowView(row: Row): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(8))
        }
        container.addView(row.title, fillWidth())
        container.addView(row.detail, fillWidth())
        container.addView(row.health, fillWidth())
        container.addView(spaced(4))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(row.star, row.up, row.test, row.remove).forEach { b ->
            b.isAllCaps = false
            b.textSize = 11.5f
            b.setTextColor(subColor)
            b.setBackgroundColor(0x00000000)
            b.setPadding(dp(2), 0, dp(2), 0)
            b.minWidth = 0
            b.minimumWidth = 0
            buttons.addView(b, LinearLayout.LayoutParams(0, dp(36), 1f))
        }
        row.star.setOnClickListener {
            settings = settings.copy(preferredId = row.backend.id)
            rows.forEach { it.render() }
        }
        row.up.setOnClickListener {
            val i = rows.indexOf(row)
            if (i > 0) {
                val moved = ArrayList(rows)
                moved.add(i - 1, moved.removeAt(i))
                rows.clear()
                rows.addAll(moved)
                settings = settings.copy(backends = moved.map { it.backend })
                // moving to the top is explicit: that AI is asked first now
                if (i - 1 == 0) settings = settings.copy(preferredId = row.backend.id)
                rebuildRows()
            }
        }
        row.test.setOnClickListener {
            if (!row.busy) runTests(listOf(row), finishAfter = true)
        }
        row.remove.setOnClickListener {
            val removed = rows.removeAt(rows.indexOf(row))
            if (settings.preferredId == removed.backend.id) settings = settings.copy(preferredId = "")
            settings = settings.copy(backends = rows.map { it.backend })
            rebuildRows()
            syncHeader()
        }
        container.addView(buttons, fillWidth())
        return container
    }

    private fun addBackend() {
        val model = modelEdit.text.toString().trim()
        if (model.isEmpty()) {
            toast("Type a model id first")
            return
        }
        if (rows.any { it.backend.kind == newKind && it.backend.model == model }) {
            toast("That model is already in the chain")
            return
        }
        val id = AiConfigStore.uniqueId(newKind, model, rows.mapTo(HashSet()) { it.backend.id })
        val backend = AiBackend(
            id = id,
            label = AiConfigStore.prettyModelId(model),
            kind = newKind,
            model = model,
            apiKey = addKeyEdit.text.toString().trim(),
            baseUrl = baseUrlEdit.text.toString().trim(),
            acceptsAudio = true,
            enabled = true
        )
        rows.add(Row(backend))
        settings = settings.copy(
            backends = rows.map { it.backend },
            preferredId = settings.preferredId.ifBlank { id }
        )
        modelEdit.setText("")
        addKeyEdit.setText("")
        baseUrlEdit.setText("")
        rebuildRows()
        syncHeader()
    }

    private fun syncHeader() {
        attemptsButton.text = "Try ${settings.maxAttempts} AIs"
        retriesButton.text = "${settings.attemptsPerBackend}× per AI"
        cooldownButton.text = "Wait ${fmtShort(settings.cooldownMs)}"
    }

    /**
     * Everything on screen as a config, with the default key applied. A backend
     * that still holds the OLD default key is rotated to the new one, so one
     * edit in this field updates exactly the AIs that were using it.
     */
    private fun currentSettings(): AiSettings {
        val key = keyEdit.text.toString().trim()
        val backends = rows.map { row ->
            val b = row.backend
            when {
                b.apiKey.isBlank() && key.isNotEmpty() -> b.copy(apiKey = key)
                loadedDefaultKey.isNotEmpty() && b.apiKey == loadedDefaultKey && b.apiKey != key -> b.copy(apiKey = key)
                else -> b
            }
        }
        return settings.copy(
            backends = backends,
            failoverEnabled = failoverCheck.isChecked,
            preferredId = backends.firstOrNull { it.id == settings.preferredId }?.id
                ?: backends.firstOrNull()?.id
                ?: ""
        )
    }

    // endregion

    // region testing

    private fun testAll() {
        if (rows.isEmpty()) {
            toast("Add an AI first")
            return
        }
        runTests(rows.toList(), finishAfter = false)
    }

    /**
     * Pings each AI in chain order. Results are saved as health, so a manual
     * test also decides who is asked first next time — the same rule the
     * keyboard applies after a dictation.
     */
    private fun runTests(targets: List<Row>, finishAfter: Boolean) {
        val snapshot = currentSettings()
        val keyed = snapshot.backends.associateBy { it.id }
        targets.forEach { row ->
            row.busy = true
            row.test.isEnabled = false
        }
        testAllButton.isEnabled = false
        showStatus(if (targets.size == 1) "Testing ${targets.first().backend.displayName}…" else "Testing ${targets.size} AIs…")
        val context = applicationContext
        Thread {
            var live = snapshot
            val summary = StringBuilder()
            targets.forEach { row ->
                val backend = keyed[row.backend.id] ?: row.backend
                val started = System.currentTimeMillis()
                val outcome: AiOutcome = try {
                    AiOutcome.Success(AiClient.ping(backend), System.currentTimeMillis() - started)
                } catch (t: Throwable) {
                    if (t is AiCallException) {
                        AiOutcome.Failure(t.kind, t.message ?: "failed", System.currentTimeMillis() - started)
                    } else {
                        AiOutcome.Failure(AiErrorKind.UNKNOWN, t.message ?: "failed", System.currentTimeMillis() - started)
                    }
                }
                live = AiFailover.applyOutcome(
                    live,
                    AiFailover.RunResult(
                        backend = if (outcome is AiOutcome.Success) backend else null,
                        text = (outcome as? AiOutcome.Success)?.text.orEmpty(),
                        attempts = listOf(AiAttempt(backend.id, backend.displayName, outcome))
                    ),
                    System.currentTimeMillis()
                )
                summary.append(
                    when (outcome) {
                        is AiOutcome.Success -> "${backend.displayName}: works ✓  "
                        is AiOutcome.Failure -> "${backend.displayName}: ${outcome.kind.userHint}  "
                    }
                )
                val settled = live
                runOnUiThread {
                    row.busy = false
                    row.test.isEnabled = true
                    row.backend = settled.backend(backend.id) ?: backend
                    rows.forEach { it.render() }
                }
            }
            try {
                AiConfigStore.save(context, live)
            } catch (t: Throwable) {
                Log.e(TAG, "saving AI test results failed", t)
            }
            runOnUiThread {
                testAllButton.isEnabled = true
                settings = live
                showStatus(
                    (summary.toString().trim().ifEmpty { "Done" }) + " · saved"
                )
                if (finishAfter) {
                    Handler(Looper.getMainLooper()).postDelayed({ finish() }, 1000)
                }
            }
        }.start()
    }

    // endregion

    private fun save() {
        val snapshot = currentSettings()
        if (snapshot.backends.isEmpty()) {
            toast("Add at least one AI")
            return
        }
        settings = AiConfigStore.save(this, snapshot)
        loadedDefaultKey = keyEdit.text.toString().trim()
        syncRows()
        val chain = AiFailover.plan(settings, System.currentTimeMillis(), needAudio = true)
        val live = AiFailover.ready(settings, System.currentTimeMillis(), needAudio = true).size
        showStatus(
            "Saved ✓ — $live of ${settings.backends.size} AI(s) ready · first: " +
                (chain.firstOrNull()?.displayName ?: "none") +
                if (settings.failoverEnabled && chain.size > 1) " · failover ×${chain.size}" else " · no failover"
        )
        toast("Saved — go back and tap the mic")
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 1400)
    }

    // region small helpers

    private fun hintForKey(): String = if (newKind == AiKind.GEMINI) "AIza…" else "sk-…"

    private fun modelHint(): String =
        if (newKind == AiKind.GEMINI) AiSettings.DEFAULT_GEMINI_MODEL else "gpt-4o-mini"

    /** Always on the UI thread: tests report from a worker. */
    private fun showStatus(msg: String) {
        runOnUiThread {
            statusText.visibility = View.VISIBLE
            statusText.text = msg
        }
    }

    private fun editText(hint: String): EditText = EditText(this).apply {
        textSize = 14f
        setTextColor(fgColor)
        setHintTextColor(subColor)
        this.hint = hint
        maxLines = 1
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setBackgroundColor(cardColor)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    /**
     * An API key field: masked, and with suggestions/autocorrect off so the
     * keyboard's own dictionary never learns or rewrites a secret.
     */
    private fun secretEditText(hint: String): EditText = editText(hint).apply {
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        typeface = Typeface.MONOSPACE
    }

    /** A caption above one tap-to-change control, so the value has a label. */
    private fun captioned(title: String, hint: String, control: Button): LinearLayout {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        line.addView(
            TextView(this).apply {
                text = title
                textSize = 13.5f
                setTextColor(fgColor)
            }
        )
        line.addView(
            TextView(this).apply {
                text = hint
                textSize = 11.5f
                setTextColor(subColor)
            }
        )
        line.addView(
            control,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
            )
        )
        return line
    }

    private fun fillWidth(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    )

    /** Views sharing one horizontal line. */
    private fun rowOf(vararg parts: Pair<View, Float>): LinearLayout {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        parts.forEach { (view, weight) ->
            line.addView(
                view,
                LinearLayout.LayoutParams(0, dp(46), weight).apply { marginEnd = dp(8) }
            )
        }
        return line
    }

    private fun secondaryButton(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13.5f
            setTextColor(fgColor)
            setBackgroundColor(cardColor)
            setOnClickListener { onClick() }
        }

    private fun textButton(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 12.5f
            setTextColor(subColor)
            setBackgroundColor(0x00000000)
            setOnClickListener { onClick() }
        }

    private fun fmtShort(ms: Long): String {
        val seconds = ms / 1000
        return when {
            seconds < 60 -> "$seconds sec"
            seconds < 3600 -> "${seconds / 60} min"
            else -> "${seconds / 3600} h"
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun spaced(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp))
    }

    private fun label(text: String, color: Int = fgColor): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setTextColor(color)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()

    companion object {
        private const val TAG = "OneLitonIME"
        private val COOLDOWNS = longArrayOf(30_000L, 120_000L, 600_000L, 1_800_000L)
    }
}
