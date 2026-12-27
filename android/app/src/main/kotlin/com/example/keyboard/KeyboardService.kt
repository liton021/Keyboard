package com.example.keyboard

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import android.content.ClipDescription
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.icu.text.BreakIterator
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import com.example.keyboard.KeyboardLayout.EDGE_KEY_WEIGHT
import com.example.keyboard.KeyboardLayout.LETTER_ROW1
import com.example.keyboard.KeyboardLayout.LETTER_ROW2
import com.example.keyboard.KeyboardLayout.LETTER_ROW3
import com.example.keyboard.KeyboardLayout.NUMBERS
import com.example.keyboard.KeyboardLayout.ShiftMode
import com.example.keyboard.KeyboardLayout.afterCommit
import com.example.keyboard.KeyboardLayout.autoCapitalizeMode
import com.example.keyboard.KeyboardLayout.letterLabel
import com.example.keyboard.KeyboardLayout.nextShiftTap
import com.example.keyboard.KeyboardLayout.secondRowInset
import com.example.keyboard.KeyboardLayout.shiftLongPress
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Lipiswar Keyboard — native English/Bengali IME.
 *
 * Layout:
 *  - one top row: tools, offline suggestions, or active voice controls
 *  - number row above compact QWERTY keys; letters retain number long presses
 *  - symbols: two pages (1234 page included) + "=<\" alternate set
 *  - bottom row: ?123 · comma · language switch · space · . · return icon
 *  - breathing strip below the keys (space for the system IME switcher)
 */
class KeyboardService : InputMethodService() {

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var container: LinearLayout? = null
    private var navigationStrip: View? = null
    private var navigationBottom = 0
    private var enterKey: KeyView? = null

    private var shiftMode = ShiftMode.OFF
    private var symbolAlt = false
    private val isShifted: Boolean get() = shiftMode != ShiftMode.OFF
    private val letterKeyViews = mutableListOf<KeyView>()
    private var shiftKeyView: KeyView? = null
    private var page = Page.LETTERS
    private var editorPolicy = EditorPolicy.fromInputType(InputType.TYPE_CLASS_TEXT)
    private var keyboardLanguage = KeyboardLanguage.ENGLISH
    private val effectiveLanguage: KeyboardLanguage
        get() = if (editorPolicy.phonetic && phoneticEngine != null) keyboardLanguage else KeyboardLanguage.ENGLISH

    // The current word composes in the editor; only completed, eligible tokens are learned.
    private var phoneticEngine: PhoneticEngine? = null
    private val composition = ComposingSession { phoneticEngine?.convert(it) ?: it }
    private val suggestionExecutor = Executors.newSingleThreadExecutor()
    private var predictionEngine: PredictionEngine? = null
    private var emojiCatalog: EmojiCatalog? = null
    private val personal by lazy { PersonalRepository.get(this) }
    private val clipboardRepository by lazy { ClipboardRepository.get(this) }
    @Volatile private var typingSettings = AppSettings()
    private var committedTail = ""
    private var candidateSnapshot: String? = null
    private val learningContext = mutableListOf<String>()
    private val learnedEdits = java.util.ArrayDeque<Pair<LearningEvent, String>>()
    private var wordEligible = true
    private var autoSpace = false
    private var acceptedBoundary = false
    private var lastOwnEdit = 0L
    private var panel = Panel.KEYS
    private var panelView: View? = null
    private val systemClipboard by lazy { getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipboardCopies = Channel<ClipboardCapture>(32, BufferOverflow.DROP_OLDEST)
    private val clipboardImages = Channel<() -> Unit>(16, BufferOverflow.DROP_OLDEST)
    @Volatile private var clipboardEpoch = 0L
    private var clipboardBlocked = false
    private var blockedClipTimestamp = 0L
    private var lastClipboardObservation = 0L
    private val reconcileClipboard = Runnable { captureClipboard() }
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard(newCopyEvent = true) }
    @Volatile private var suggestionRevision = 0L
    @Volatile private var editorSessionId = 0L
    @Volatile private var destroyed = false
    private var typingMode = false
    private var predictions = emptyList<Prediction>()
    private var toolbarView: LinearLayout? = null
    private var renderedToolbarMode: ToolbarMode? = null
    private var renderedVoiceState: VoiceState? = null
    private var renderedVoiceMode: VoiceMode? = null
    private var voiceMode = VoiceMode.RECORD
    private val suggestionViews = mutableListOf<TextView>()
    private var toolbarRefreshPosted = false
    private var selectionStart = -1
    private var selectionEnd = -1
    private var composingStart = -1
    private var composingEnd = -1
    private var selectionRevision = 0L
    private var ownComposingRevision = -1L
    private var ownComposingAt = 0L
    private val suggestionTypeface by lazy { ResourcesCompat.getFont(this, R.font.hind_siliguri_medium) }

    // Voice dictation state (BYOK, with an automatic failover chain)
    private var voiceState = VoiceState.IDLE
    private var recorder: MediaRecorder? = null
    private var pcmRecorder: PcmVoiceRecorder? = null
    private var liveSession: GeminiLiveClient.Session? = null
    private var livePreview = ""
    private var liveRecording = false
    private val liveText = LiveEditorSession()
    private var liveConnection: InputConnection? = null
    private var recordingFile: File? = null
    private var recordingMimeType = "audio/ogg"
    private var recordingStartedMs = 0L
    private var recordingSettings = AiSettings.EMPTY
    private var recordingChain = emptyList<AiBackend>()
    @Volatile private var voiceRequestId = 0L
    private var voiceStatusView: TextView? = null
    private var voiceError: String? = null
    /** Which AIs are configured, who is last-known-good, and their health. */
    @Volatile private var aiSettings: AiSettings = AiSettings.EMPTY
    /** How many of them could answer right now (cooldowns applied). */
    @Volatile private var aiReadyCount = 0
    private var voiceAttemptNote: String? = null
    private var voiceAttemptFallback = false

    private var hapticsEnabled = true
    private var soundEnabled = false
    private var themeMode = "system"

    private val backspaceRepeat = object : Runnable {
        override fun run() {
            deleteBackward()
            handler.postDelayed(this, BACKSPACE_REPEAT_MS)
        }
    }

    /** Ticks while recording: updates the timer and enforces the 3:00 cap. */
    private val voiceTimer = object : Runnable {
        override fun run() {
            if (voiceState != VoiceState.RECORDING) return
            if (System.currentTimeMillis() - recordingStartedMs >= VOICE_MAX_MS) {
                Log.d(TAG, "voice: 3:00 cap reached — auto-sending")
                stopRecordingAndTranscribe()
            } else {
                updateVoiceStatus()
                handler.postDelayed(this, 250)
            }
        }
    }

    // region Lifecycle

    override fun onCreate() {
        super.onCreate()
        // Log every crash in this process so "keeps stopping" is diagnosable:
        //   adb logcat -s OneLitonIME
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception on $thread", throwable)
            previous?.uncaughtException(thread, throwable)
        }
        loadPrefs()
        EmojiSupport.initialize(this)
        startClipboardCapture()
        serviceScope.launch {
            SettingsRepository.get(this@KeyboardService).state.collectLatest { prefs ->
                val visualChange = themeMode != prefs.theme || keyboardLanguage.code != prefs.language
                val personalChange = typingSettings.learnTyping != prefs.learnTyping || typingSettings.rememberEmoji != prefs.rememberEmoji
                val historyChanged = typingSettings.clipboardHistory != prefs.clipboardHistory
                val clipboardChange = historyChanged || typingSettings.clipboardRetentionHours != prefs.clipboardRetentionHours
                applyClipboardSettings(prefs)
                if (personalChange) { learningContext.clear(); learnedEdits.clear(); requestSuggestions() }
                hapticsEnabled = prefs.haptics
                soundEnabled = prefs.sound
                themeMode = prefs.theme
                voiceMode = prefs.voiceMode
                if (keyboardLanguage.code != prefs.language) {
                    finishComposition()
                    keyboardLanguage = KeyboardLanguage.fromCode(prefs.language)
                    typingMode = false
                }
                aiSettings = prefs.ai
                aiReadyCount = AiFailover.ready(voiceMode.filter(prefs.ai), System.currentTimeMillis(), true).size
                if (visualChange) rebuild() else refreshToolbar()
                if (clipboardChange) {
                    (panelView as? ClipboardPanel)?.settingsChanged()
                    if (historyChanged && prefs.clipboardHistory && isInputViewShown) captureClipboard()
                }
                if (personalChange) (panelView as? EmojiPanel)?.refreshRecents()
            }
        }
        loadPhoneticEngine()
        loadSuggestionsInBackground()
    }

    override fun onDestroy() {
        destroyed = true
        clipboardEpoch++
        systemClipboard.removePrimaryClipChangedListener(clipboardListener)
        clipboardCopies.cancel()
        clipboardImages.cancel()
        handler.removeCallbacks(reconcileClipboard)
        editorSessionId++
        suggestionRevision++
        stopBackspaceRepeat()
        cancelVoice(keepLiveText = true)
        composition.finish(currentInputConnection?.let(::composingEditor))
        suggestionExecutor.shutdownNow()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        Log.d(TAG, "onCreateInputView")
        loadPrefs()
        try {
            container = object : LinearLayout(this) {
                override fun shouldDelayChildPressedState() = false
            }.apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette().background)
                clipChildren = false
                clipToPadding = false
                setPadding(referencePx(3), 0, referencePx(3), 0)
                ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                    navigationBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                    updateNavigationStrip()
                    insets
                }
            }
            rebuild()
            container?.post { refreshNavigationInsets() }
            return container!!
        } catch (t: Throwable) {
            // Never let a layout bug take down the whole keyboard.
            Log.e(TAG, "onCreateInputView failed — showing fallback view", t)
            container = null
            return TextView(this).apply {
                text = "Lipiswar Keyboard failed to start. Check: adb logcat -s OneLitonIME"
                setTextColor(palette().keyText)
                setBackgroundColor(palette().background)
                setPadding(dp(16), dp(24), dp(16), dp(24))
            }
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        container?.post { refreshNavigationInsets() }
        reconcileClipboardOnOpen()
    }

    override fun onWindowHidden() {
        handler.removeCallbacks(reconcileClipboard)
        super.onWindowHidden()
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        editorPolicy = EditorPolicy.fromInputType(info?.inputType ?: 0, info?.imeOptions ?: 0)
    }

    private fun refreshNavigationInsets() {
        val root = container ?: return
        val insets = ViewCompat.getRootWindowInsets(root)
        if (insets != null) navigationBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        updateNavigationStrip()
        ViewCompat.requestApplyInsets(root)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        Log.d(TAG, "onStartInputView inputType=${info?.inputType} restarting=$restarting")
        editorSessionId++
        cancelVoice(keepLiveText = true)
        loadPrefs()
        editorPolicy = EditorPolicy.fromInputType(info?.inputType ?: 0, info?.imeOptions ?: 0)
        // A restart in the same editor does not necessarily call onFinishInput.
        composition.startEditor(currentInputConnection?.let(::composingEditor))
        typingMode = false
        suggestionRevision++
        predictions = emptyList()
        candidateSnapshot = null
        panel = Panel.KEYS
        resetLearningContext()
        committedTail = if (editorPolicy.suggestions) {
            (if (Build.VERSION.SDK_INT >= 30) info?.getInitialTextBeforeCursor(CONTEXT_LIMIT, 0)?.toString() else null)
                ?: currentInputConnection?.let { readBeforeCursor(it, CONTEXT_LIMIT) }.orEmpty()
        } else ""
        autoSpace = false
        acceptedBoundary = false
        selectionStart = info?.initialSelStart ?: -1
        selectionEnd = info?.initialSelEnd ?: -1
        composingStart = -1
        composingEnd = -1
        ownComposingRevision = -1L
        shiftMode = ShiftMode.OFF
        symbolAlt = false
        page = if (editorPolicy.numeric) Page.SYMBOLS_1 else Page.LETTERS
        try {
            // refresh the AI chain so the toolbar status is accurate
            loadAiConfig()
            rebuild()
            reconcileClipboardOnOpen()
        } catch (t: Throwable) {
            Log.e(TAG, "rebuild failed", t)
        }
    }

    // NOTE: the globe-ish "IME switcher" button Android sometimes draws in the
    // bottom-right is SYSTEM-drawn (nav-bar level): it appears when the device
    // setting for it is on AND multiple IMEs are enabled. IMEs cannot remove
    // it — InputMethodService.shouldOfferSwitchingToNextInputMethod() is
    // `final` on SDK 36. Gboard handles it by reserving a bottom bar for it;
    // we do the same with the BREATH_BAR strip below the keys.

    override fun onFinishInputView(finishingInput: Boolean) {
        // Finish the visible word before the editor connection goes away.
        composition.finish(currentInputConnection?.let(::composingEditor))
        editorSessionId++
        suggestionRevision++
        typingMode = false
        predictions = emptyList()
        candidateSnapshot = null
        resetLearningContext()
        stopBackspaceRepeat()
        cancelVoice(keepLiveText = true)
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        editorSessionId++
        suggestionRevision++
        composition.finish(currentInputConnection?.let(::composingEditor))
        stopBackspaceRepeat()
        cancelVoice(keepLiveText = true)
        super.onFinishInput()
    }

    // SDK 35+ stubs mark the parameter @NonNull, so the override must be
    // non-null (a nullable override no longer matches the signature).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rebuild()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selectionRevision++
        selectionStart = newSelStart
        selectionEnd = newSelEnd
        composingStart = candidatesStart
        composingEnd = candidatesEnd
        if (composition.active && !hasVerifiedComposingRange()) {
            val connection = currentInputConnection
            // Callbacks can arrive late while fast typing. A reported cursor
            // outside a composing span, a selection, or different current text
            // is unsafe; an older end offset alone is not enough to discard it.
            val outsideReportedSpan = candidatesStart >= 0 && candidatesEnd >= 0 && newSelEnd != candidatesEnd
            val moved = newSelStart != newSelEnd || outsideReportedSpan
            val before = if (moved) null else connection?.let { readBeforeCursor(it, composition.displayed.length) }
            if (moved || KeyboardUiState.compositionDisplaced(composition.displayed, null, before)) {
                composition.finish(connection?.let(::composingEditor))
                suggestionRevision++
                predictions = emptyList()
                syncPredictionContext(connection)
            } else if (before == composition.displayed) rememberComposingWrite()
        }
        if (!composition.active && newSelStart != newSelEnd) {
            candidateSnapshot = null
            predictions = emptyList()
            resetLearningContext()
        } else if (!composition.active && newSelEnd != oldSelEnd && SystemClock.uptimeMillis() - lastOwnEdit > 250) {
            // A slow editor can acknowledge our own commit long after 250 ms.
            // Keep its already rendered candidates when the actual text agrees.
            if (syncPredictionContext(currentInputConnection)) requestSuggestions()
        }
        scheduleToolbarRefresh()
    }

    @Suppress("DEPRECATION")
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val requestedLanguage = KeyboardLanguage.fromCode(newSubtype.locale)
        val nextLanguage = if (requestedLanguage == KeyboardLanguage.BANGLA && phoneticEngine == null) {
            Toast.makeText(this, "Bangla typing is temporarily unavailable.", Toast.LENGTH_SHORT).show()
            KeyboardLanguage.ENGLISH
        } else requestedLanguage
        if (nextLanguage != keyboardLanguage) {
            // Android can change subtypes independently of our globe key.
            if (voiceState != VoiceState.IDLE) {
                cancelVoice()
                Toast.makeText(this, "Voice input cancelled after language change.", Toast.LENGTH_SHORT).show()
            }
            finishComposition()
            keyboardLanguage = nextLanguage
            saveLanguage()
            shiftMode = ShiftMode.OFF
            typingMode = false
            rebuild()
        }
    }

    // endregion

    // region Layout

    private fun rebuild() {
        val root = container ?: return
        letterKeyViews.clear()
        shiftKeyView = null
        root.setBackgroundColor(palette().background)
        root.setPadding(referencePx(3), 0, referencePx(3), 0)
        root.removeAllViews()
        panelView = null
        if (panel != Panel.KEYS) {
            toolbarView = null
            val content = when (panel) {
                Panel.CLIPBOARD -> ClipboardPanel(this, palette(), serviceScope, clipboardRepository, { typingSettings },
                    { enabled -> serviceScope.launch { SettingsRepository.get(this@KeyboardService).update { it.copy(clipboardHistory = enabled) } } },
                    { closePanel() }, ::pasteClipboard)
                Panel.EMOJI -> emojiCatalog?.let { catalog -> EmojiPanel(this, palette(), serviceScope, catalog, personal,
                    { editorPolicy.personalized && typingSettings.rememberEmoji }, { phoneticEngine?.convert(it) ?: it },
                    { closePanel() }, ::insertEmoji, ::deleteBackward) }
                else -> null
            }
            if (content != null) {
                panelView = content
                root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(TOOLBAR_ROW_DP + NUMBER_ROW_DP + KEY_ROW_DP * 3 + BOTTOM_ROW_DP)))
                addNavigationStrip(root)
                return
            }
            panel = Panel.KEYS
        }
        root.addView(toolbarRow())
        when (page) {
            Page.LETTERS -> {
                root.addView(numberRow())
                root.addView(letterRow1())
                root.addView(letterRow2())
                root.addView(letterRow3())
                root.addView(bottomRowLetters())
            }
            Page.SYMBOLS_1 -> {
                root.addView(symbolGrid(symbolRow1(),
                    if (symbolAlt) altSymbolRow2() else symbolRow2(), symbolRow3()))
                root.addView(bottomRowSymbols("1234"))
            }
            Page.SYMBOLS_2 -> {
                root.addView(symbolGrid(symbols2Row1(), symbols2Row2(), symbols2Row3()))
                root.addView(bottomRowSymbols("123"))
            }
        }
        // Gboard-style "breathing" strip: keeps the keys off the screen edge
        // and gives the system-drawn IME switcher button (bottom-right, when
        // the device setting shows it) its own strip instead of overlapping
        // the keys — exactly what Gboard's bottom bar does.
        addNavigationStrip(root)
    }

    private fun addNavigationStrip(root: LinearLayout) {
        root.addView(View(this).apply {
            navigationStrip = this
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, navigationStripHeight()
            )
        })
    }

    private fun updateNavigationStrip() {
        val strip = navigationStrip ?: return
        val height = navigationStripHeight()
        if (strip.layoutParams.height != height) {
            strip.layoutParams = strip.layoutParams.apply { this.height = height }
        }
    }

    // Gesture navigation can report a smaller inset than the system IME
    // hide/switcher buttons. Reserve their full control row plus separation.
    private fun navigationStripHeight(): Int = maxOf(dp(BREATH_BAR_DP), navigationBottom) + dp(NAVIGATION_GAP_DP)

    /** One fixed-height row: tools, word suggestions, or ongoing voice input. */
    private fun toolbarRow(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(TOOLBAR_ROW_DP)
        ).apply { bottomMargin = dp(ROW_GAP_DP) }
        setPadding(dp(KEY_MARGIN_DP), 0, dp(KEY_MARGIN_DP), 0)
        toolbarView = this
        renderedToolbarMode = null
        refreshToolbar()
    }

    private fun refreshToolbar() {
        val row = toolbarView ?: return
        val mode = KeyboardUiState.toolbar(
            voiceActive = voiceState != VoiceState.IDLE,
            typing = typingMode,
            suggestionsAllowed = editorPolicy.suggestions
        )
        if (mode != renderedToolbarMode || (mode == ToolbarMode.VOICE && voiceState != renderedVoiceState) ||
            (mode == ToolbarMode.TOOLS && voiceMode != renderedVoiceMode)) {
            row.removeAllViews()
            voiceStatusView = null
            suggestionViews.clear()
            when (mode) {
                ToolbarMode.TOOLS -> buildToolsRow(row)
                ToolbarMode.SUGGESTIONS -> buildSuggestionRow(row)
                ToolbarMode.VOICE -> buildVoiceRow(row)
            }
            renderedToolbarMode = mode
            renderedVoiceState = voiceState
            renderedVoiceMode = voiceMode
        }
        if (mode == ToolbarMode.SUGGESTIONS) updateSuggestionViews() else updateVoiceStatus()
    }

    private fun scheduleToolbarRefresh() {
        val row = toolbarView ?: return
        if (toolbarRefreshPosted) return
        toolbarRefreshPosted = true
        row.postOnAnimation {
            toolbarRefreshPosted = false
            if (!destroyed) refreshToolbar()
        }
    }

    private fun buildToolsRow(row: LinearLayout) {
        row.addView(makeKey(
            weight = 1.8f, rowHeightDp = TOOLBAR_ROW_DP, flat = true, iconDp = 20,
            iconRes = R.drawable.ic_gear, onClick = { openAiSettings() }
        ).apply { contentDescription = "AI settings" })
        if (editorPolicy.clipboard) row.addView(makeKey(
            weight = 1.8f, rowHeightDp = TOOLBAR_ROW_DP, flat = true, iconDp = 20,
            iconRes = R.drawable.ic_clipboard, onClick = { openPanel(Panel.CLIPBOARD) }
        ).apply { contentDescription = "Open clipboard" })
        addVoiceStatus(row)
        if (editorPolicy.voice) {
            row.addView(makeKey(
                weight = 3f, rowHeightDp = TOOLBAR_ROW_DP, flat = true,
                label = "${voiceMode.label} ↔", sp = 13f,
                onClick = {
                    val next = if (voiceMode == VoiceMode.RECORD) VoiceMode.LIVE else VoiceMode.RECORD
                    serviceScope.launch(Dispatchers.IO) {
                        SettingsRepository.get(this@KeyboardService).update { it.copy(voiceMode = next) }
                    }
                },
            ).apply { contentDescription = "Voice mode: ${voiceMode.label}; tap to switch" })
            val mic = makeKey(
                weight = 1.8f, rowHeightDp = TOOLBAR_ROW_DP, flat = true,
                iconRes = R.drawable.ic_mic, onClick = { onMicPressed() }
            ).apply { contentDescription = if (voiceMode == VoiceMode.LIVE) "Start live transcription" else "Start recording" }
            mic.setOnLongClickListener { openAiSettings(); true }
            row.addView(mic)
        }
    }

    private fun buildVoiceRow(row: LinearLayout) {
        val cancel = makeKey(
            weight = 1.8f, rowHeightDp = TOOLBAR_ROW_DP, flat = true,
            label = "×", sp = 24f, onClick = { cancelVoice() }
        ).apply { contentDescription = "Cancel voice input" }
        row.addView(cancel)
        addVoiceStatus(row)
        if (voiceState == VoiceState.RECORDING) {
            row.addView(makeKey(
                weight = 1.8f, rowHeightDp = TOOLBAR_ROW_DP, flat = true,
                active = true, iconRes = if (liveRecording) R.drawable.ic_done else R.drawable.ic_send,
                onClick = { onSendPressed() }
            ).apply { contentDescription = if (liveRecording) "Finish live transcription" else "Send recording for transcription" })
        }
    }

    private fun addVoiceStatus(row: LinearLayout) {
        val status = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 8f)
        }
        voiceStatusView = status
        row.addView(status)
    }

    private fun buildSuggestionRow(row: LinearLayout) {
        row.addView(makeKey(
            weight = 0.55f, rowHeightDp = TOOLBAR_ROW_DP, flat = true,
            label = "⋯", sp = 23f, onClick = { typingMode = false; refreshToolbar() }
        ).apply { contentDescription = "Show keyboard tools" })
        if (editorPolicy.clipboard) row.addView(makeKey(
            weight = 0.55f, rowHeightDp = TOOLBAR_ROW_DP, flat = true, iconDp = 18,
            iconRes = R.drawable.ic_clipboard, onClick = { openPanel(Panel.CLIPBOARD) }
        ).apply { contentDescription = "Open clipboard" })
        val colors = palette()
        repeat(3) {
            val candidate = EmojiSupport.text(this).apply {
                gravity = Gravity.CENTER
                textSize = 16f
                typeface = suggestionTypeface
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(4), 0, dp(4), 0)
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 12, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                setTextColor(colors.keyText)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(1), dp(4), dp(1), dp(4))
                }
                var pressedTarget: CandidateTap? = null
                setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) pressedTarget = tag as? CandidateTap
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL) pressedTarget = null
                    false
                }
                setOnClickListener {
                    val target = pressedTarget ?: tag as? CandidateTap
                    pressedTarget = null
                    if (target != null) { onKeyFeedback(this); chooseSuggestion(target) }
                }
                setOnLongClickListener {
                    val target = pressedTarget ?: tag as? CandidateTap
                    pressedTarget = null
                    if (target != null && target.snapshot == candidateSnapshot && target.raw == composition.raw &&
                        target.editor == editorSessionId && editorPolicy.personalized) {
                        suggestionExecutor.execute { runCatching { personal.forget(target.prediction.text) }; handler.post { requestSuggestions() } }
                        Toast.makeText(this@KeyboardService, "Suggestion removed", Toast.LENGTH_SHORT).show()
                    }
                    true
                }
            }
            suggestionViews.add(candidate)
            row.addView(candidate)
        }
        if (editorPolicy.voice) row.addView(makeKey(
            weight = 0.55f, rowHeightDp = TOOLBAR_ROW_DP, flat = true, iconDp = 19,
            iconRes = R.drawable.ic_mic, onClick = { onMicPressed() }
        ).apply { contentDescription = if (voiceMode == VoiceMode.LIVE) "Start live transcription" else "Start recording" })
    }

    private fun suggestionSlots(): List<Prediction?> = KeyboardUiState.suggestionSlots(
        composition.displayed.takeIf { composition.active }, predictions.map { it.text }
    ).map { text -> text?.let { value -> predictions.firstOrNull { it.text == value } ?: Prediction(value) } }

    private fun updateSuggestionViews() {
        if (suggestionViews.size != 3) return
        val current = composition.displayed.takeIf { composition.active }
        val slots = suggestionSlots()
        val snapshot = candidateSnapshot
        val canChoose = snapshot != null && selectionStart == selectionEnd
        val colors = palette()
        for (i in suggestionViews.indices) {
            val prediction = slots[i]
            val word = prediction?.text
            val view = suggestionViews[i]
            val text = word.orEmpty()
            if (!TextUtils.equals(view.text, text)) view.text = text
            val enabled = word != null && canChoose
            view.tag = if (enabled && prediction != null && snapshot != null) {
                CandidateTap(prediction, snapshot, composition.raw, editorSessionId)
            } else null
            if (view.isEnabled != enabled) view.isEnabled = enabled
            view.isFocusable = enabled
            val style = if (word == null) 0 else if (current != null && i == 1) 1 else 2
            if (view.isSelected != (style == 1) || (view.background == null) != (style == 0)) {
                view.isSelected = style == 1
                view.setTextColor(if (style == 1) colors.onAccent else colors.keyText)
                view.background = if (style == 0) null else RippleDrawable(ColorStateList.valueOf(colors.wideKeyPressed),
                    GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(if (style == 1) colors.accent else Color.TRANSPARENT) },
                    GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(Color.WHITE) })
            }
            val alpha = if (word != null && !canChoose) 0.65f else 1f
            if (view.alpha != alpha) view.alpha = alpha
            val description = if (word != null) "Choose $word" else null
            if (!TextUtils.equals(view.contentDescription, description)) view.contentDescription = description
        }
    }

    private fun hasVerifiedComposingRange(): Boolean = KeyboardUiState.hasVerifiedComposingRange(
        composition.displayed.takeIf { composition.active }, selectionStart, selectionEnd, composingStart, composingEnd
    )

    private fun canContinueComposing(): Boolean = hasVerifiedComposingRange() ||
        (ownComposingRevision == selectionRevision && SystemClock.uptimeMillis() - ownComposingAt <= 300L)

    private fun rememberComposingWrite() {
        ownComposingRevision = selectionRevision
        ownComposingAt = SystemClock.uptimeMillis()
    }

    private fun letterRow1(): LinearLayout =
        rowOf(*LETTER_ROW1.indices.map { i -> letterKey(LETTER_ROW1[i].toString(), NUMBERS[i].toString()) }.toTypedArray())

    private fun numberRow(): LinearLayout = rowOf(
        *NUMBERS.map { symbolKey(it.toString(), NUMBER_ROW_DP, 20f) }.toTypedArray(), heightDp = NUMBER_ROW_DP,
    )

    /** Keep the editor and bottom controls still when switching symbol pages. */
    private fun symbolGrid(vararg rows: LinearLayout): LinearLayout = object : LinearLayout(this) {
        override fun shouldDelayChildPressedState() = false
    }.apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            dp(NUMBER_ROW_DP + KEY_ROW_DP * 3 + ROW_GAP_DP * 4))
        for (row in rows) {
            row.layoutParams = (row.layoutParams as LinearLayout.LayoutParams).apply { height = 0; weight = 1f }
            for (i in 0 until row.childCount) {
                row.getChildAt(i).layoutParams = (row.getChildAt(i).layoutParams as LinearLayout.LayoutParams).apply {
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                }
            }
            addView(row)
        }
    }

    private fun letterRow2(): LinearLayout =
        rowOf(
            spacer(secondRowInset()),
            *LETTER_ROW2.map { c -> letterKey(c.toString(), null) }.toTypedArray(),
            spacer(secondRowInset())
        )

    private fun letterRow3(): LinearLayout =
        rowOf(shiftKey(), *LETTER_ROW3.map { c -> letterKey(c.toString(), null) }.toTypedArray(), backspaceKey())

    private fun symbolRow1(): LinearLayout =
        rowOf(*symbols("1 2 3 4 5 6 7 8 9 0"))

    private fun symbolRow2(): LinearLayout =
        rowOf(*symbols("@ # \$ _ & - + ( ) /"))

    private fun altSymbolRow2(): LinearLayout =
        rowOf(*symbols("! \" # \$ % & ' ( ) *"))

    private fun symbolRow3(): LinearLayout {
        val altKey = makeKey(weight = 1.6f, wide = true, active = symbolAlt, label = "=<\\", sp = 13f, bold = true) {
            symbolAlt = !symbolAlt
            rebuild()
        }
        val rest = if (symbolAlt) symbols("~ ^ [ { | } ]") else symbols("* \" ' : ; ! ?")
        return rowOf(altKey, *rest, backspaceKey())
    }

    private fun symbols2Row1(): LinearLayout =
        rowOf(*symbols("- = < > | \\ _ ` ~ ÷"))

    private fun symbols2Row2(): LinearLayout =
        rowOf(*symbols("[ ] { } ^ & # % × ©"))

    private fun symbols2Row3(): LinearLayout {
        val altKey = makeKey(weight = 1.6f, wide = true, active = symbolAlt, label = "=<\\", sp = 13f, bold = true) {
            symbolAlt = !symbolAlt
            rebuild()
        }
        val rest = if (symbolAlt) symbols("± ≈ ≠ ∞ µ ∆ Ω") else symbols("€ £ ¥ ¢ § ¶ °")
        return rowOf(altKey, *rest, backspaceKey())
    }

    private fun bottomRowLetters(): LinearLayout {
        val mode = makeKey(weight = 1.5f, wide = true, pill = true, label = "?123", sp = 14f, rowHeightDp = BOTTOM_ROW_DP) {
            finishComposition()
            page = Page.SYMBOLS_1
            symbolAlt = false
            rebuild()
        }
        val comma = makeKey(weight = 1f, wide = true, label = ",", superScript = "☺", sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(",")
        }.apply { contentDescription = "Comma; hold for emoji" }
        comma.setOnLongClickListener {
            openPanel(Panel.EMOJI)
            true
        }
        val globe = makeKey(weight = 1f, wide = true, iconRes = R.drawable.ic_globe, rowHeightDp = BOTTOM_ROW_DP) {
            switchLanguage()
        }.apply { contentDescription = "Switch English and Bangla; hold for keyboard picker" }
        globe.setOnLongClickListener {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            true
        }
        val space = makeKey(
            weight = 4f, label = effectiveLanguage.label, sp = 14f,
            rowHeightDp = BOTTOM_ROW_DP
        ) {
            commitRaw(" ")
        }.apply { contentDescription = "Space, ${effectiveLanguage.label}" }
        val punctuation = if (effectiveLanguage == KeyboardLanguage.BANGLA) "।" else "."
        val dot = makeKey(weight = 1f, wide = true, label = punctuation, sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(punctuation)
        }
        if (punctuation != ".") dot.setOnLongClickListener { commitRaw("."); true }
        enterKey = makeKey(weight = 1.5f, wide = true, pill = true, accent = true, iconRes = R.drawable.ic_enter, rowHeightDp = BOTTOM_ROW_DP) {
            pressEnter()
        }
        return rowOf(mode, comma, globe, space, dot, enterKey!!, heightDp = BOTTOM_ROW_DP, bottomRow = true)
    }

    private fun bottomRowSymbols(pageTarget: String): LinearLayout {
        val abc = makeKey(weight = 1.5f, wide = true, pill = true, label = "ABC", sp = 14f, rowHeightDp = BOTTOM_ROW_DP) {
            page = Page.LETTERS
            symbolAlt = false
            rebuild()
        }
        val comma = makeKey(weight = 1f, wide = true, label = ",", sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(",")
            returnToLettersIfNeeded()
        }
        val pageKey = makeKey(weight = 1f, wide = true, label = pageTarget, sp = 11f, bold = true, rowHeightDp = BOTTOM_ROW_DP) {
            page = if (page == Page.SYMBOLS_1) Page.SYMBOLS_2 else Page.SYMBOLS_1
            symbolAlt = false
            rebuild()
        }
        val space = makeKey(
            weight = 4f, label = effectiveLanguage.label, sp = 14f,
            rowHeightDp = BOTTOM_ROW_DP
        ) {
            commitRaw(" ")
        }.apply { contentDescription = "Space, ${effectiveLanguage.label}" }
        val dot = makeKey(weight = 1f, wide = true, label = ".", sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(".")
            returnToLettersIfNeeded()
        }
        enterKey = makeKey(weight = 1.5f, wide = true, pill = true, accent = true, iconRes = R.drawable.ic_enter, rowHeightDp = BOTTOM_ROW_DP) {
            pressEnter()
            returnToLettersIfNeeded()
        }
        return rowOf(abc, comma, pageKey, space, dot, enterKey!!, heightDp = BOTTOM_ROW_DP, bottomRow = true)
    }

    private fun letterKey(c: String, superDigit: String?): KeyView {
        // The visible label must follow shift just like the committed character.
        val label = letterLabel(c, isShifted)
        val key = makeKey(weight = 1f, label = label, sp = 22f) { commitChar(c) }
        key.tag = c
        key.contentDescription = letterDescription(label, superDigit)
        letterKeyViews += key
        if (superDigit != null) {
            // Tap enters the letter; holding retains its number shortcut.
            key.setOnLongClickListener {
                commitRaw(superDigit)
                true
            }
        }
        return key
    }

    private fun letterDescription(label: String, digit: String?): String =
        if (digit == null) label else "$label; hold for $digit"

    private fun shiftKey(): KeyView {
        val key = makeKey(
            weight = EDGE_KEY_WEIGHT,
            wide = true,
            active = isShifted,
            iconRes = R.drawable.ic_shift
        ) {
            // tap: advance the shift state machine (one-shot -> caps lock -> off)
            shiftMode = nextShiftTap(shiftMode)
            refreshShift()
        }
        key.setOnLongClickListener {
            shiftMode = shiftLongPress(shiftMode)
            refreshShift()
            true
        }
        shiftKeyView = key
        // ensure colors reflect current state
        refreshShift()
        return key
    }

    private fun backspaceKey(): KeyView {
        val key = makeKey(weight = EDGE_KEY_WEIGHT, wide = true, iconRes = R.drawable.ic_backspace) {
            deleteBackward()
        }.apply { contentDescription = "Backspace" }
        key.setOnLongClickListener {
            startBackspaceRepeat()
            true
        }
        key.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP ||
                event.action == MotionEvent.ACTION_CANCEL
            ) {
                stopBackspaceRepeat()
            }
            false
        }
        return key
    }

    private fun symbols(s: String): Array<KeyView> =
        s.split(" ").map { symbolKey(it) }.toTypedArray()

    private fun symbolKey(c: String, rowHeightDp: Float = KEY_ROW_DP, sp: Float = 18f): KeyView {
        val key = makeKey(weight = 1f, label = c, sp = sp, rowHeightDp = rowHeightDp) {
            commitRaw(c)
            returnToLettersIfNeeded()
        }
        key.contentDescription = c
        // In Bangla text, hold a digit for its Bengali form. Numeric/PIN fields
        // stay ASCII because the target editor may reject Bengali numerals.
        if (effectiveLanguage == KeyboardLanguage.BANGLA && c.length == 1 && c[0] in '0'..'9') {
            val digit = "০১২৩৪৫৬৭৮৯"[c[0] - '0'].toString()
            key.setOnLongClickListener { commitRaw(digit); returnToLettersIfNeeded(); true }
            key.contentDescription = "$c; hold for $digit"
        }
        return key
    }

    private fun makeKey(
        weight: Float,
        rowHeightDp: Float = KEY_ROW_DP,
        wide: Boolean = false,
        flat: Boolean = false,
        active: Boolean = false,
        accent: Boolean = false,
        label: String = "",
        sp: Float = 20f,
        bold: Boolean = false,
        superScript: String? = null,
        iconRes: Int = 0,
        iconDp: Int = 22,
        pill: Boolean = false,
        onClick: (() -> Unit)? = null
    ): KeyView {
        val p = palette()
        val highlighted = active || accent
        // Consistent small corners make the grid legible. Only the two end
        // controls on the bottom row use capsule shapes.
        val radius = when {
            pill -> rowHeightDp / 2f
            wide || flat -> KEY_CORNER_RADIUS_FN_DP
            else -> KEY_CORNER_RADIUS_DP
        }
        val key = KeyView(this).apply {
            contentDescription = label.takeIf { it.isNotEmpty() }
            keyColors = when {
                highlighted -> p.accent to p.accentPressed
                flat -> 0x00000000 to p.wideKeyPressed
                wide -> p.wideKey to p.wideKeyPressed
                else -> p.key to p.keyPressed
            }
            // Borderless by design: only a palette that sets a border colour
            // gets a stroke (see KeyView), so highlighted keys use the fill.
            borderColor = when {
                highlighted || flat -> 0x00000000
                wide -> p.wideKeyBorder
                else -> p.keyBorder
            }
            activeBorderColor = borderColor
            this.active = highlighted
            cornerRadiusDp = radius
            keyElevation = 0f
            val insetTop = if (flat) 0f else referenceDp(5)
            val insetBottom = if (flat) 0f else referenceDp(if (rowHeightDp == NUMBER_ROW_DP) 7 else 9)
            val keyHeight = rowHeightDp - insetTop - insetBottom
            layoutParams = LinearLayout.LayoutParams(0, dp(keyHeight), weight).apply {
                leftMargin = dp(KEY_MARGIN_DP)
                rightMargin = dp(KEY_MARGIN_DP)
                if (!flat) {
                    topMargin = dp(insetTop)
                    bottomMargin = dp(insetBottom)
                }
            }
        }
        key.setContent(
            label = label,
            sp = sp,
            bold = bold,
            superScript = superScript,
            iconRes = iconRes,
            iconDp = iconDp,
            labelColor = if (highlighted) p.onAccent else p.keyText,
            superColor = if (highlighted) p.onAccent else p.superColor
        )
        key.onPress = { onKeyFeedback(key) }
        key.setOnClickListener {
            if (onClick == null) return@setOnClickListener
            onClick()
        }
        return key
    }

    private fun rowOf(
        vararg views: View,
        heightDp: Float = KEY_ROW_DP,
        bottomRow: Boolean = false,
    ): LinearLayout {
        val row = ReferenceKeyRow(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
            ).apply {
                if (heightDp != BOTTOM_ROW_DP) bottomMargin = dp(ROW_GAP_DP)
            }
        }
        views.forEach {
            if (bottomRow && it is KeyView) (it.layoutParams as LinearLayout.LayoutParams).bottomMargin = referencePx(4)
            row.addView(it)
        }
        // Android buttons otherwise ignore taps in the visible key margins.
        // Route those small gutters to the nearest key, keeping Android's
        // normal long-press, cancellation, and multi-touch handling on keys.
        var gutterTarget: View? = null
        row.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                gutterTarget = views.filterIsInstance<KeyView>().minByOrNull { key ->
                    kotlin.math.abs(event.x - (key.left + key.right) / 2f)
                }?.takeIf { key ->
                    event.x >= key.left - dp(KEY_MARGIN_DP * 2) &&
                        event.x <= key.right + dp(KEY_MARGIN_DP * 2)
                }
            }
            val target = gutterTarget
            if (target == null) false else {
                val forwarded = MotionEvent.obtain(event)
                forwarded.offsetLocation(-target.left.toFloat(), -target.top.toFloat())
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    forwarded.setLocation(forwarded.x.coerceIn(1f, target.width - 1f),
                        forwarded.y.coerceIn(1f, target.height - 1f))
                }
                try { target.dispatchTouchEvent(forwarded) } finally { forwarded.recycle() }
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) gutterTarget = null
                true
            }
        }
        return row
    }

    private fun spacer(weight: Float): Space = Space(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, 1, weight)
    }

    // endregion

    // region Voice dictation (BYOK + automatic multi-AI failover)

    private fun onMicPressed() {
        when (voiceState) {
            VoiceState.IDLE -> startRecording()
            VoiceState.RECORDING -> {
                Log.d(TAG, "voice: cancelled")
                cancelVoice()
            }
            VoiceState.TRANSCRIBING -> Unit
        }
    }

    private fun onSendPressed() {
        if (voiceState == VoiceState.RECORDING) stopRecordingAndTranscribe()
    }

    private fun startRecording() {
        if (!editorPolicy.voice) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            openAiSettings()
            showVoiceStatus("Allow microphone access in voice settings")
            return
        }
        val settings = loadAiConfig()
        val chain = voiceMode.plan(settings, System.currentTimeMillis())
        if (chain.isEmpty()) {
            openAiSettings()
            showVoiceStatus("Enable a ${voiceMode.label} model with a key in Voice settings")
            return
        }
        recordingSettings = settings
        recordingChain = chain
        if (voiceMode == VoiceMode.LIVE) {
            startPcmRecording(settings, chain)
            return
        }
        finishComposition()
        val useOgg = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val file = File(cacheDir, "dictation_${System.currentTimeMillis()}.${if (useOgg) "ogg" else "m4a"}")
        var newRecorder: MediaRecorder? = null
        try {
            @Suppress("DEPRECATION")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()
            newRecorder = rec
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setOutputFormat(MediaRecorder.OutputFormat.OGG)
                    setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                    setAudioSamplingRate(48000)
                    setAudioEncodingBitRate(32000)
                } else {
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(44100)
                    setAudioEncodingBitRate(64000)
                }
                setAudioChannels(1)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            recordingFile = file
            recordingMimeType = if (useOgg) "audio/ogg" else "audio/mp4"
            recordingStartedMs = System.currentTimeMillis()
            voiceRequestId++
            voiceState = VoiceState.RECORDING
            voiceError = null
            voiceAttemptNote = null
            voiceAttemptFallback = false
            refreshToolbar()
            handler.post(voiceTimer)
            Log.d(
                TAG,
                "voice: recording started, chain = " +
                    chain.joinToString(" → ") { it.displayName }
            )
        } catch (t: Throwable) {
            try { newRecorder?.release() } catch (_: Throwable) { }
            recorder = null
            recordingFile = null
            voiceState = VoiceState.IDLE
            handler.removeCallbacks(voiceTimer)
            file.delete()
            Log.e(TAG, "voice: could not start recording", t)
            refreshToolbar()
            showVoiceStatus("Could not start recording")
        }
    }

    private fun stopRecordingAndTranscribe() {
        if (voiceState != VoiceState.RECORDING) return
        handler.removeCallbacks(voiceTimer)
        pcmRecorder?.let {
            voiceState = VoiceState.TRANSCRIBING
            voiceAttemptNote = "Finishing live transcription…"
            refreshToolbar()
            it.stop()
            return
        }
        val file = recordingFile
        val mimeType = recordingMimeType
        try { recorder?.stop() } catch (t: Throwable) { Log.e(TAG, "voice: recorder.stop failed", t) }
        try { recorder?.release() } catch (_: Throwable) { }
        recorder = null
        recordingFile = null // the worker owns and deletes the file from here
        voiceState = VoiceState.TRANSCRIBING
        refreshToolbar()

        if (file == null || file.length() < 1024) {
            file?.delete()
            voiceState = VoiceState.IDLE
            refreshToolbar()
            showVoiceStatus("Recording was too short")
            return
        }

        val stamp = AsyncStamp(editorSessionId, ++voiceRequestId)
        val settings = recordingSettings
        val chain = recordingChain
        if (chain.isEmpty()) {
            file.delete()
            voiceState = VoiceState.IDLE
            refreshToolbar()
            showVoiceStatus("No usable AI — add a key and a model (tap the gear)")
            return
        }
        transcribeFile(file, mimeType, settings, chain, stamp)
    }

    private fun startPcmRecording(settings: AiSettings, chain: List<AiBackend>) {
        finishComposition()
        val stamp = AsyncStamp(editorSessionId, ++voiceRequestId)
        val file = File(cacheDir, "dictation_${System.currentTimeMillis()}.wav")
        liveText.reset()
        liveConnection = currentInputConnection
        liveRecording = true
        livePreview = ""
        voiceError = null
        voiceAttemptNote = null
        voiceAttemptFallback = false
        try {
            val session = GeminiLiveClient.connect(chain.first()) { text ->
                handler.post {
                    if (stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, editorPolicy.voice)) {
                        applyLiveTranscript(text)
                    }
                }
            }
            liveSession = session
            recordingFile = file
            recordingStartedMs = System.currentTimeMillis()
            voiceState = VoiceState.RECORDING
            pcmRecorder = PcmVoiceRecorder(file, audio = { session?.sendPcm(it) }) { recorded, error ->
                handler.post {
                    if (!stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, editorPolicy.voice)) {
                        session?.close()
                        recorded?.delete()
                    } else {
                        pcmRecorder = null
                        recordingFile = null
                        handler.removeCallbacks(voiceTimer)
                        if (error != null || recorded == null || recorded.length() < 1_024) {
                            session?.close()
                            recorded?.delete()
                            liveSession = null
                            liveRecording = false
                            livePreview = ""
                            clearLiveEditor(keep = false)
                            voiceState = VoiceState.IDLE
                            refreshToolbar()
                            showVoiceStatus(if (error == null && recorded != null) "Recording was too short" else "Could not record the microphone")
                        } else {
                            voiceState = VoiceState.TRANSCRIBING
                            refreshToolbar()
                            transcribeFile(recorded, "audio/wav", settings, chain, stamp, session)
                        }
                    }
                }
            }.also { it.start() }
            refreshToolbar()
            handler.post(voiceTimer)
        } catch (_: Exception) {
            liveSession?.close()
            liveSession = null
            liveRecording = false
            recordingFile = null
            file.delete()
            clearLiveEditor(keep = false)
            voiceState = VoiceState.IDLE
            refreshToolbar()
            showVoiceStatus("Could not start live transcription")
        }
    }

    /** Replace the Live composing span in the editor; keep toolbar preview as fallback. */
    private fun applyLiveTranscript(text: String) {
        val connection = liveConnection
        if (connection != null && liveText.supported) {
            val applied = try {
                connection.beginBatchEdit()
                try { liveText.update(text, composingEditor(connection)) } finally { connection.endBatchEdit() }
            } catch (t: Throwable) {
                Log.w(TAG, "voice: live editor update failed", t)
                false
            }
            if (applied) {
                livePreview = ""
                updateVoiceStatus()
                return
            }
        }
        livePreview = text.takeLast(72)
        updateVoiceStatus()
    }

    private fun resetLiveEditor() {
        liveText.reset()
        liveConnection = null
    }

    /** Finish (keep visible words) or discard the current Live editor span. */
    private fun clearLiveEditor(keep: Boolean) {
        val connection = liveConnection
        if (connection != null) {
            try {
                val editor = composingEditor(connection)
                if (keep) liveText.keep(editor) else liveText.discard(editor)
            } catch (t: Throwable) {
                Log.w(TAG, "voice: live editor cleanup failed", t)
            }
        }
        resetLiveEditor()
    }

    private fun transcribeFile(
        file: File, mimeType: String, settings: AiSettings, chain: List<AiBackend>,
        stamp: AsyncStamp, streamed: GeminiLiveClient.Session? = null,
    ) {
        val context = applicationContext
        Thread {
            // Bail out before reading anything if this request is already stale.
            if (!stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true)) {
                streamed?.close()
                file.delete()
                return@Thread
            }
            // Encode once; every AI in the chain reuses the same payload.
            val audio = try {
                Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
            } catch (t: Throwable) {
                Log.e(TAG, "voice: could not read the recording", t)
                null
            }
            file.delete()
            if (audio == null) {
                streamed?.close()
                postVoiceResult(stamp, settings, "Could not read the recording")
                return@Thread
            }
            val audioB64: String = audio
            // Skip sending if cancellation has been observed before this check.
            if (!stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true)) {
                streamed?.close()
                return@Thread
            }
            var streamedAttempt = streamed
            val result = AiFailover.run(
                planned = chain,
                attemptsPerBackend = settings.attemptsPerBackend,
                isCancelled = {
                    !stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true)
                },
                onAttempt = { backend, backendIndex, attemptIndex ->
                    announceAttempt(stamp, backend.displayName, backendIndex, chain.size, attemptIndex, settings.attemptsPerBackend)
                }
            ) { backend ->
                val startedAt = System.currentTimeMillis()
                try {
                    val firstStream = streamedAttempt
                    streamedAttempt = null
                    val text = if (firstStream != null) firstStream.use {
                        it.finishAudio()
                        it.awaitTranscript { !stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true) }
                    } else AiClient.complete(backend, TRANSCRIBE_PROMPT, audioB64, mimeType) {
                        !stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true)
                    }
                    AiOutcome.Success(text, System.currentTimeMillis() - startedAt)
                } catch (t: Throwable) {
                    if (!stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true)) {
                        Log.d(TAG, "voice: ${backend.displayName} aborted (cancelled)")
                        AiOutcome.Failure(AiErrorKind.CANCELLED, "cancelled", 0L)
                    } else {
                        val kind = if (t is AiCallException) t.kind else AiErrorKind.UNKNOWN
                        Log.e(TAG, "voice: ${backend.displayName} failed ($kind)", t)
                        AiOutcome.Failure(
                            kind,
                            t.message ?: "${backend.displayName} did not answer",
                            System.currentTimeMillis() - startedAt
                        )
                    }
                }
            }
            streamed?.close()
            // Health is recorded even if the user walked off mid-chain, so the
            // next message starts from the AI that actually works.
            val updated = try {
                AiConfigStore.saveHealth(context, settings, result)
            } catch (t: Throwable) {
                Log.e(TAG, "voice: could not save AI health", t)
                AiFailover.applyOutcome(settings, result, System.currentTimeMillis())
            }
            aiSettings = updated
            if (result.cancelled) {
                handler.post {
                    if (stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, true)) {
                        voiceState = VoiceState.IDLE
                        voiceAttemptNote = null
                        refreshToolbar()
                    }
                }
                return@Thread
            }
            when {
                result.succeeded -> postVoiceResult(
                    stamp,
                    updated,
                    AiFailover.fallbackNote(result) ?: "",
                    commit = result.text
                )
                else -> postVoiceResult(
                    stamp,
                    updated,
                    "Error: ${AiFailover.failureText(result)}"
                )
            }
        }.start()
    }

    /** Publishes the chain outcome on the main thread, editor-guarded. */
    private fun postVoiceResult(
        stamp: AsyncStamp,
        settings: AiSettings,
        message: String,
        commit: String? = null
    ) {
        handler.post {
            // A cancelled request or an old editor must never receive text.
            if (!stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, editorPolicy.voice)) return@post
            // Invalidate any queued Live preview callback for this finished request.
            voiceRequestId++
            aiSettings = settings
            aiReadyCount = AiFailover.ready(voiceMode.filter(settings), System.currentTimeMillis(), true).size
            voiceState = VoiceState.IDLE
            liveSession = null
            liveRecording = false
            livePreview = ""
            voiceAttemptNote = null
            voiceAttemptFallback = false
            if (commit != null) {
                finishComposition()
                val editor = liveConnection?.let(::composingEditor)
                val committedLive = editor != null && liveText.commitFinal(commit, editor)
                if (!committedLive) {
                    if (editor != null) {
                        // A visible interim span could not be replaced; remove it
                        // before inserting the final text so words never duplicate.
                        try { liveText.discard(editor) } catch (_: Throwable) { }
                    }
                    currentInputConnection?.commitText(commit, 1)
                }
                resetLiveEditor()
                Log.d(TAG, "voice: committed ${commit.length} chars")
                refreshToolbar()
                if (message.isNotEmpty()) showVoiceStatus(message)
            } else {
                clearLiveEditor(keep = false)
                refreshToolbar()
                showVoiceStatus(message)
            }
        }
    }

    /**
     * "Transcribing… AI 2/3 · GPT-4o" — and, on a retry of the same AI,
     * "Retrying AI 2/3 (try 2/2) · GPT-4o", so the wait is explained.
     */
    private fun announceAttempt(
        stamp: AsyncStamp,
        label: String,
        backendIndex: Int,
        backendTotal: Int,
        attemptIndex: Int,
        attemptsPerBackend: Int
    ) {
        handler.post {
            if (voiceState != VoiceState.TRANSCRIBING ||
                !stamp.isCurrent(editorSessionId, voiceRequestId, !destroyed, editorPolicy.voice)) return@post
            voiceAttemptFallback = backendIndex > 1 || attemptIndex > 1
            voiceAttemptNote = when {
                backendTotal > 1 && attemptIndex > 1 ->
                    "Retrying AI $backendIndex/$backendTotal · $label (try $attemptIndex/$attemptsPerBackend)"
                backendTotal > 1 -> "Transcribing… AI $backendIndex/$backendTotal · $label"
                attemptIndex > 1 -> "Retrying $label (try $attemptIndex/$attemptsPerBackend)"
                else -> "Transcribing… $label"
            }
            updateVoiceStatus()
        }
    }

    private fun cancelVoice(keepLiveText: Boolean = false) {
        // A request already sent over the network may still finish, but its
        // result is ignored after cancellation or an editor change.
        voiceRequestId++
        clearLiveEditor(keep = keepLiveText)
        pcmRecorder?.cancel()
        pcmRecorder = null
        liveSession?.close()
        liveSession = null
        liveRecording = false
        livePreview = ""
        handler.removeCallbacks(voiceTimer)
        if (voiceState == VoiceState.RECORDING) {
            try { recorder?.stop() } catch (_: Throwable) { }
        }
        try { recorder?.release() } catch (_: Throwable) { }
        recorder = null
        recordingFile?.delete()
        recordingFile = null
        recordingSettings = AiSettings.EMPTY
        recordingChain = emptyList()
        voiceAttemptNote = null
        voiceAttemptFallback = false
        if (voiceState != VoiceState.IDLE) {
            voiceState = VoiceState.IDLE
            refreshToolbar()
        }
    }

    private fun showVoiceStatus(msg: String) {
        voiceError = msg
        if (voiceStatusView == null) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        else updateVoiceStatus()
        handler.postDelayed({
            if (voiceState == VoiceState.IDLE && voiceError == msg) {
                voiceError = null
                updateVoiceStatus()
            }
        }, 5000)
    }

    private fun updateVoiceStatus() {
        val v = voiceStatusView ?: return
        val p = palette()
        var msg = "Tap the mic to dictate"
        var color = p.superColor
        when {
            !editorPolicy.voice -> {
                msg = "Private field — voice off"
                color = p.superColor
            }
            voiceState == VoiceState.RECORDING -> {
                val elapsed = (System.currentTimeMillis() - recordingStartedMs) / 1000
                msg = if (liveRecording) {
                    when {
                        liveSession?.hasFailed == true -> "Connection lost · ✓ to retry"
                        liveSession?.isReady != true -> "Connecting live · ${fmtTime(elapsed)}"
                        livePreview.isBlank() -> "● Live · ${fmtTime(elapsed)} / 3:00"
                        else -> livePreview
                    }
                } else "● Record · ${fmtTime(elapsed)} / 3:00"
                color = p.bad
            }
            voiceState == VoiceState.TRANSCRIBING -> {
                msg = voiceAttemptNote ?: "Transcribing…"
                // Amber while a retry/backup is answering instead of the first try.
                color = if (voiceAttemptFallback) p.warn else p.superColor
            }
            voiceError != null -> {
                msg = voiceError!!
                color = p.bad
            }
            aiReadyCount == 0 -> {
                val modeSettings = voiceMode.filter(aiSettings)
                msg = when {
                    !modeSettings.hasUsableBackend -> "Enable a ${voiceMode.label} model · gear"
                    modeSettings.configuredBackends.none { it.acceptsAudio } -> "Enable audio · Voice settings"
                    else -> "AIs cooling down — tap the mic to retry"
                }
                color = if (aiSettings.hasUsableBackend) p.warn else p.bad
            }
        }
        if (editorPolicy.voice && voiceState == VoiceState.IDLE &&
            aiReadyCount > 0 && voiceError == null
        ) {
            val switching = aiSettings.failoverEnabled && aiReadyCount > 1
            msg = when {
                switching -> "Ready · $aiReadyCount AIs"
                aiReadyCount > 1 -> "Ready · $aiReadyCount AIs"
                else -> "Ready — key ✓"
            }
            color = p.good
        }
        v.text = msg
        v.contentDescription = if (liveRecording && livePreview.isNotEmpty()) "Live transcript: $livePreview" else msg
        v.setTextColor(color)
    }

    /**
     * The AI chain — every provider, key and health record — from the shared
     * native settings repository. Never
     * throws: a broken config falls back to the built-in Gemini entry, so the
     * mic and the gear always have something to show and to retry on.
     */
    private fun loadAiConfig(): AiSettings {
        val settings = try {
            AiConfigStore.load(this)
        } catch (t: Throwable) {
            Log.e(TAG, "loadAiConfig failed", t)
            AiSettings.EMPTY
        }.normalized()
        aiSettings = settings
        aiReadyCount = AiFailover.ready(voiceMode.filter(settings), System.currentTimeMillis(), true).size
        Log.d(
            TAG,
            "ai config: ${settings.backends.size} backend(s) ready=$aiReadyCount " +
                "preferred=${settings.preferredId.ifBlank { "none" }} " +
                "failover=${settings.failoverEnabled}/x${settings.maxAttempts}"
        )
        return settings
    }

    private fun fmtTime(totalSeconds: Long): String =
        "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"

    // endregion

    // region Text input, composition, and suggestions

    private fun composingEditor(ic: InputConnection): ComposingEditor = object : ComposingEditor {
        override fun setComposing(text: String): Boolean = ic.setComposingText(text, 1)
        override fun commit(text: String): Boolean = ic.commitText(text, 1)
        override fun finishComposing(): Boolean = ic.finishComposingText()
    }

    // Some custom editors cannot provide surrounding or selected text.
    private fun readSelectedText(ic: InputConnection): CharSequence? {
        if (BuildConfig.DEBUG) TypingDiagnostics.editorRead()
        return try { ic.getSelectedText(0) } catch (_: Exception) { null }
    }

    private fun readBeforeCursor(ic: InputConnection, length: Int): String? {
        if (BuildConfig.DEBUG) TypingDiagnostics.editorRead()
        return try { ic.getTextBeforeCursor(length, 0)?.toString() } catch (_: Exception) { null }
    }

    private fun commitChar(c: String) {
        val started = if (BuildConfig.DEBUG && TypingDiagnostics.enabled) System.nanoTime() else 0L
        try { commitCharInternal(c) } finally {
            if (started != 0L) TypingDiagnostics.keyCompleted(System.nanoTime() - started)
        }
    }

    private fun commitCharInternal(c: String) {
        preserveLiveTextBeforeTyping()
        val ic = currentInputConnection ?: return
        // A confirmed composing range or a recent accepted write with no
        // intervening selection callback avoids querying the editor on every key.
        if (composition.active && !canContinueComposing()) {
            finishCompositionIfCursorMoved(ic, readSelectedText(ic))
        }
        if (!composition.active) {
            syncPredictionContext(ic)
            wordEligible = committedTail.lastOrNull()?.let { !PredictionText.wordPart(it) && !it.isDigit() } ?: true
        }
        autoSpace = false
        acceptedBoundary = false
        val out = if (isShifted) c.uppercase(Locale.ROOT) else c
        val useComposition = editorPolicy.shouldCompose(effectiveLanguage)
        val wasDirectOnly = composition.directOnly
        ic.beginBatchEdit()
        val inserted = try {
            if (useComposition) composition.type(out, effectiveLanguage, composingEditor(ic))
            else {
                composition.finish(composingEditor(ic))
                ic.commitText(out, 1)
            }
        } finally {
            ic.endBatchEdit()
        }
        if (!inserted) return
        lastOwnEdit = SystemClock.uptimeMillis()
        if (composition.active) rememberComposingWrite()
        if (!wasDirectOnly && composition.directOnly && effectiveLanguage == KeyboardLanguage.BANGLA) {
            Toast.makeText(this, "This field does not support Bangla composition; typing in English instead.", Toast.LENGTH_LONG).show()
        }
        if (editorPolicy.suggestions) typingMode = true
        requestSuggestions()
        val newMode = afterCommit(shiftMode)
        if (newMode != shiftMode) {
            shiftMode = newMode
            refreshShift()
        }
    }

    private fun commitRaw(text: String) {
        preserveLiveTextBeforeTyping()
        val ic = currentInputConnection ?: return
        if (composition.active && !canContinueComposing()) finishCompositionIfCursorMoved(ic, readSelectedText(ic))
        if (!composition.active) syncPredictionContext(ic)
        val word = composition.displayed.takeIf { composition.active }
        val prefixConnected = word == null && committedTail.lastOrNull()?.let { PredictionText.wordPart(it) || it.isDigit() } == true
        val canLearnWord = wordEligible && word != null
        finishComposition()
        if (autoSpace && text in listOf(",", ".", "!", "?", ";", ":", "।") && readBeforeCursor(ic, 1) == " ") {
            ic.deleteSurroundingText(1, 0)
            committedTail = committedTail.dropLast(1)
        }
        autoSpace = false
        ic.beginBatchEdit()
        val inserted = try { ic.commitText(text, 1) } finally { ic.endBatchEdit() }
        if (!inserted) return
        lastOwnEdit = SystemClock.uptimeMillis()
        if (word != null) {
            val terminated = text.firstOrNull()?.let { !PredictionText.wordPart(it) && !it.isDigit() } == true
            if (canLearnWord && terminated) learnToken(Prediction(word), false, committedTail + word)
            else if (!terminated) resetLearningContext()
            committedTail = (committedTail + word).takeLast(CONTEXT_LIMIT)
        } else if (prefixConnected && text.firstOrNull()?.isDigit() == true) resetLearningContext()
        committedTail = (committedTail + text).takeLast(CONTEXT_LIMIT)
        acceptedBoundary = false
        if (text.any { it in ".!?।\n\r" }) resetLearningContext()
        if (editorPolicy.suggestions) typingMode = true
        requestSuggestions()
        if (text == " ") maybeAutoCapitalize()
    }

    /** Typing while Live text is in the field stops streaming and keeps what is visible. */
    private fun preserveLiveTextBeforeTyping() {
        if (liveRecording && voiceState != VoiceState.IDLE) {
            cancelVoice(keepLiveText = true)
        }
    }

    private fun finishComposition() {
        composition.finish(currentInputConnection?.let(::composingEditor))
        composingStart = -1
        composingEnd = -1
        ownComposingRevision = -1L
        suggestionRevision++
        predictions = emptyList()
        candidateSnapshot = null
        refreshToolbar()
    }

    private fun finishCompositionIfCursorMoved(ic: InputConnection, selected: CharSequence?) {
        if (!composition.active) return
        val before = readBeforeCursor(ic, composition.displayed.length)
        if (KeyboardUiState.compositionDisplaced(composition.displayed, selected, before)) {
            // finishComposingText keeps the old word; the next edit uses the
            // editor's current cursor/selection instead of replacing that word.
            finishComposition()
        }
    }

    private fun deleteBackward() {
        preserveLiveTextBeforeTyping()
        val ic = currentInputConnection ?: return
        autoSpace = false
        acceptedBoundary = false
        lastOwnEdit = SystemClock.uptimeMillis()
        val editor = composingEditor(ic)
        // A selection takes precedence over the composing buffer. Its contents
        // are inspected only transiently and are never stored or logged.
        val selected = if (hasVerifiedComposingRange()) null else readSelectedText(ic)
        val hasSelection = !selected.isNullOrEmpty() ||
            (selectionStart >= 0 && selectionEnd >= 0 && selectionStart != selectionEnd)
        if (hasSelection) {
            finishComposition()
            ic.commitText("", 1)
            syncPredictionContext(ic)
            requestSuggestions()
            return
        }
        if (!hasVerifiedComposingRange()) finishCompositionIfCursorMoved(ic, selected)
        if (composition.active && composition.backspace(editor)) {
            if (composition.active) rememberComposingWrite()
            if (editorPolicy.suggestions) typingMode = true
            requestSuggestions()
            return
        }
        if (!editorPolicy.sensitive) {
            // ICU's character iterator respects combining marks, conjuncts, and
            // surrogate pairs much better than deleting one UTF-16 code unit.
            val before = readBeforeCursor(ic, 128)
            if (!before.isNullOrEmpty()) {
                val last = learnedEdits.peekLast()
                if (last != null && before.endsWith(last.second.takeLast(128))) {
                    learnedEdits.removeLast()
                    learningContext.clear(); learningContext.addAll(last.first.context)
                    val generation = personal.generation
                    suggestionExecutor.execute { runCatching { personal.learn(last.first, -1, generation) } }
                }
                val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
                iterator.setText(before)
                val boundary = iterator.preceding(before.length)
                val emojiLength = emojiCatalog?.suffixLength(before) ?: 0
                if (emojiLength > 0) ic.deleteSurroundingText(emojiLength, 0)
                else if (boundary >= 0) ic.deleteSurroundingText(before.length - boundary, 0)
                else ic.deleteSurroundingTextInCodePoints(1, 0)
            } else {
                ic.deleteSurroundingTextInCodePoints(1, 0)
            }
        } else {
            // Don't inspect the preceding password/PIN text.
            ic.deleteSurroundingTextInCodePoints(1, 0)
        }
        committedTail = if (editorPolicy.suggestions) readBeforeCursor(ic, CONTEXT_LIMIT).orEmpty() else ""
        requestSuggestions()
    }

    private fun loadPhoneticEngine() {
        try {
            val rules = assets.open("avro/AvroPhonetic.tsv").bufferedReader(Charsets.UTF_8).use { it.readText() }
            phoneticEngine = PhoneticEngine(AvroGrammar.parse(rules))
        } catch (t: Throwable) {
            Log.e(TAG, "Could not load the bundled Bangla rules", t)
        }
    }

    private fun loadSuggestionsInBackground() {
        suggestionExecutor.execute {
            try {
                val english = assets.open("dictionaries/words_en.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
                val bangla = assets.open("dictionaries/words_bn.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
                val index = SuggestionEngine(english, bangla)
                val catalog = EmojiCatalog(assets.open("emoji/catalog.tsv").bufferedReader(Charsets.UTF_8).use { it.readLines() })
                val phrases = assets.open("dictionaries/conversations.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
                fun corpus(language: String) = assets.open("dictionaries/context_$language.tsv").bufferedReader(Charsets.UTF_8)
                    .useLines { ContextModel(it) }
                val predictor = PredictionEngine(index, phrases, catalog, corpus("en"), corpus("bn"), bangla)
                handler.post {
                    if (!destroyed) {
                        emojiCatalog = catalog
                        predictionEngine = predictor
                        requestSuggestions()
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Could not load offline suggestions", t)
            }
        }
    }

    private fun requestSuggestions() {
        val revision = ++suggestionRevision
        val current = composition.displayed.takeIf { composition.active }
        val raw = if (composition.language == KeyboardLanguage.BANGLA) composition.raw else ""
        val key = current?.let(PredictionText::normalize)
        val sound = if (raw.length >= 2) BanglaPhoneticKey.roman(raw) else ""
        predictions = if (current == null) emptyList() else predictions.filter { prediction ->
            val word = PredictionText.normalize(prediction.text)
            word != key && (word.startsWith(key.orEmpty()) || sound.isNotEmpty() &&
                BanglaPhoneticKey.of(word).any { it.startsWith(sound) })
        }
        candidateSnapshot = null
        scheduleToolbarRefresh()
        val engine = predictionEngine ?: return
        if (!typingMode || !editorPolicy.suggestions || !wordEligible && composition.active) return
        val prefix = current.orEmpty()
        if (prefix.isEmpty() && !acceptedBoundary && committedTail.lastOrNull()?.isWhitespace() != true &&
            (emojiCatalog?.suffixLength(committedTail) ?: 0) == 0) return
        val language = composition.language ?: effectiveLanguage
        val context = PredictionText.tokens(committedTail, emojiCatalog)
        if (prefix.isEmpty() && context.isEmpty()) return
        val snapshot = (committedTail + prefix).takeLast(CONTEXT_LIMIT)
        candidateSnapshot = snapshot
        val personalized = editorPolicy.personalized && typingSettings.learnTyping
        val stamp = AsyncStamp(editorSessionId, revision)
        suggestionExecutor.execute {
            if (!stamp.isCurrent(editorSessionId, suggestionRevision, !destroyed, true)) return@execute
            val result = runCatching { personal.predict(engine, language, prefix, context, personalized, raw) }.getOrElse {
                engine.predict(language, prefix, context, null, System.currentTimeMillis(), raw)
            }
            handler.post {
                if (stamp.isCurrent(editorSessionId, suggestionRevision, !destroyed, editorPolicy.suggestions) &&
                    composition.displayed == prefix && (composition.language ?: effectiveLanguage) == language
                ) {
                    predictions = result
                    scheduleToolbarRefresh()
                }
            }
        }
    }

    private data class CandidateTap(val prediction: Prediction, val snapshot: String, val raw: String, val editor: Long)

    private fun chooseSuggestion(target: CandidateTap) {
        if (!editorPolicy.suggestions || target.editor != editorSessionId || target.snapshot != candidateSnapshot ||
            target.raw != composition.raw || selectionStart != selectionEnd) return
        val chosen = target.prediction
        val ic = currentInputConnection ?: return
        // Never replace a stale word or a selection after cursor/editor changes.
        if (!readSelectedText(ic).isNullOrEmpty() || readBeforeCursor(ic, target.snapshot.length) != target.snapshot) {
            finishComposition()
            syncPredictionContext(ic)
            requestSuggestions()
            return
        }
        if (chosen.kind == CandidateKind.EMOJI) { insertEmoji(chosen.text); return }
        val leading = if (!composition.active && committedTail.lastOrNull()?.let { PredictionText.wordPart(it) } == true) " " else ""
        val after = runCatching { ic.getTextAfterCursor(1, 0) }.getOrNull()?.firstOrNull()
        val addSpace = after == null || (!after.isWhitespace() && after !in ",.!?;:।)]")
        val inserted = leading + chosen.text + if (addSpace) " " else ""
        ic.beginBatchEdit()
        val accepted = try {
            if (composition.active) composition.accept(inserted, composingEditor(ic)) else ic.commitText(inserted, 1)
        } finally { ic.endBatchEdit() }
        if (accepted) {
            lastOwnEdit = SystemClock.uptimeMillis()
            val tail = committedTail + leading + chosen.text
            learnToken(chosen, true, tail)
            committedTail = (committedTail + inserted).takeLast(CONTEXT_LIMIT)
            autoSpace = addSpace
            acceptedBoundary = true
            composingStart = -1
            composingEnd = -1
            requestSuggestions()
        }
    }

    private fun resetLearningContext() {
        learningContext.clear(); learnedEdits.clear()
    }

    private fun syncPredictionContext(ic: InputConnection?): Boolean {
        if (!editorPolicy.suggestions || ic == null) { committedTail = ""; resetLearningContext(); return true }
        val actual = readBeforeCursor(ic, CONTEXT_LIMIT) ?: run { committedTail = ""; resetLearningContext(); return true }
        val changed = actual != committedTail
        if (changed) resetLearningContext()
        committedTail = actual
        return changed
    }

    private fun learnToken(prediction: Prediction, accepted: Boolean, before: String) {
        if (!editorPolicy.personalized || !typingSettings.learnTyping) return
        if (prediction.kind == CandidateKind.WORD && !PredictionText.learnable(prediction.text)) return
        val event = LearningEvent(learningContext.takeLast(2), prediction, accepted, System.currentTimeMillis())
        learnedEdits.addLast(event to before.takeLast(CONTEXT_LIMIT))
        while (learnedEdits.size > 16) learnedEdits.removeFirst()
        learningContext += PredictionText.normalize(prediction.text)
        while (learningContext.size > 2) learningContext.removeAt(0)
        val generation = personal.generation
        suggestionExecutor.execute { runCatching { personal.learn(event, expectedGeneration = generation) } }
    }

    private fun insertEmoji(text: String) {
        preserveLiveTextBeforeTyping()
        val ic = currentInputConnection ?: return
        if (editorPolicy.sensitive || emojiCatalog?.contains(text) != true) return
        if (composition.active && !hasVerifiedComposingRange()) finishCompositionIfCursorMoved(ic, readSelectedText(ic))
        if (!composition.active) syncPredictionContext(ic)
        val word = composition.displayed.takeIf { composition.active }
        finishComposition()
        if (!ic.commitText(text, 1)) return
        lastOwnEdit = SystemClock.uptimeMillis()
        if (word != null) {
            if (wordEligible) learnToken(Prediction(word), false, committedTail + word)
            committedTail = (committedTail + word).takeLast(CONTEXT_LIMIT)
        }
        learnToken(Prediction(text, CandidateKind.EMOJI), true, committedTail + text)
        committedTail = (committedTail + text).takeLast(CONTEXT_LIMIT)
        if (editorPolicy.personalized && typingSettings.rememberEmoji) {
            val generation = personal.recentGeneration
            suggestionExecutor.execute { runCatching { personal.rememberEmoji(text, generation) } }
        }
        autoSpace = false; acceptedBoundary = true; typingMode = editorPolicy.suggestions
        requestSuggestions()
    }

    private fun openPanel(next: Panel) {
        if (next == Panel.CLIPBOARD && !editorPolicy.clipboard || editorPolicy.sensitive) return
        if (voiceState != VoiceState.IDLE) {
            if (liveRecording) cancelVoice(keepLiveText = true)
            else { Toast.makeText(this, "Finish or cancel voice input first.", Toast.LENGTH_SHORT).show(); return }
        }
        if (next == Panel.EMOJI && emojiCatalog == null) return
        panel = next
        rebuild()
        if (next == Panel.CLIPBOARD) reconcileClipboardOnOpen()
    }

    private fun closePanel() {
        panel = Panel.KEYS
        rebuild()
        requestSuggestions()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && panel != Panel.KEYS) { closePanel(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private data class ClipboardCapture(val clip: ClipData, val event: Boolean, val time: Long, val epoch: Long, val generation: Long)

    private fun startClipboardCapture() {
        serviceScope.launch(Dispatchers.IO) {
            for (copy in clipboardCopies) {
                runCatching {
                    clipboardRepository.capture(copy.clip, typingSettings.clipboardRetentionHours, copy.event, copy.time,
                        queueImage = { clipboardImages.trySend(it) }) {
                        !destroyed && copy.epoch == clipboardEpoch && copy.generation == clipboardRepository.generation &&
                            typingSettings.clipboardHistory
                    }
                }.onFailure { Log.w(TAG, "Could not save clipboard item", it) }
            }
        }
        serviceScope.launch(Dispatchers.IO) {
            for (copy in clipboardImages) runCatching(copy).onFailure { Log.w(TAG, "Could not save clipboard image", it) }
        }
        systemClipboard.addPrimaryClipChangedListener(clipboardListener)
    }

    private fun reconcileClipboardOnOpen() {
        captureClipboard()
        // Some editors regain clipboard access only after the IME window settles.
        handler.removeCallbacks(reconcileClipboard)
        handler.postDelayed(reconcileClipboard, 120L)
    }

    private fun captureClipboard(newCopyEvent: Boolean = false) {
        if (destroyed) return
        val privateEditor = currentInputEditorInfo != null && editorPolicy.privateEditor
        if (!typingSettings.clipboardHistory || privateEditor) {
            if (newCopyEvent) blockCurrentClipboard()
            return
        }
        val clip = runCatching { systemClipboard.primaryClip }.getOrNull() ?: return
        if (clipboardBlocked) {
            val timestamp = if (Build.VERSION.SDK_INT >= 26) clip.description.timestamp else 0L
            if (blockedClipTimestamp > 0L && timestamp > 0L) {
                if (timestamp <= blockedClipTimestamp) return
            } else if (!newCopyEvent) return
            clipboardBlocked = false
        }
        val time = maxOf(System.currentTimeMillis(), lastClipboardObservation + 1)
        lastClipboardObservation = time
        val result = clipboardCopies.trySend(ClipboardCapture(ClipData(clip), newCopyEvent, time, clipboardEpoch, clipboardRepository.generation))
        if (result.isFailure) Log.w(TAG, "Clipboard capture queue is unavailable")
    }

    private fun blockCurrentClipboard() {
        clipboardBlocked = true
        blockedClipTimestamp = if (Build.VERSION.SDK_INT >= 26) {
            runCatching { systemClipboard.primaryClipDescription?.timestamp }.getOrNull()?.takeIf { it > 0L }
                ?: System.currentTimeMillis()
        } else 0L
    }

    private fun applyClipboardSettings(prefs: AppSettings) {
        if (typingSettings.clipboardHistory != prefs.clipboardHistory) {
            if (prefs.clipboardHistory) blockCurrentClipboard() else clipboardEpoch++
        }
        typingSettings = prefs
    }

    private fun pasteClipboard(entry: ClipboardEntry) {
        if (!editorPolicy.clipboard) return
        val ic = currentInputConnection ?: return
        if (entry.text != null) {
            finishComposition()
            resetLearningContext()
            if (ic.commitText(entry.text, 1)) {
                lastOwnEdit = SystemClock.uptimeMillis()
                committedTail = readBeforeCursor(ic, CONTEXT_LIMIT).orEmpty()
                acceptedBoundary = false; autoSpace = false; typingMode = true
                requestSuggestions()
            }
            return
        }
        val info = currentInputEditorInfo ?: return
        if (EditorInfoCompat.getContentMimeTypes(info).none { ClipDescription.compareMimeTypes(it, entry.mime) }) {
            Toast.makeText(this, "This field does not accept images.", Toast.LENGTH_SHORT).show(); return
        }
        val stamp = AsyncStamp(editorSessionId, ++suggestionRevision)
        serviceScope.launch {
            val uri = withContext(Dispatchers.IO) { runCatching { clipboardRepository.prepareImage(entry) }.getOrNull() } ?: return@launch
            if (!stamp.isCurrent(editorSessionId, suggestionRevision, !destroyed, editorPolicy.clipboard)) return@launch
            finishComposition(); resetLearningContext()
            if (Build.VERSION.SDK_INT < 25) grantUriPermission(info.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val flags = if (Build.VERSION.SDK_INT >= 25) InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION else 0
            val sent = InputConnectionCompat.commitContent(ic, info, InputContentInfoCompat(uri,
                ClipDescription("Clipboard image", arrayOf(entry.mime)), null), flags, null)
            if (!sent) Toast.makeText(this@KeyboardService, "This field could not paste the image.", Toast.LENGTH_SHORT).show()
        }
    }

    /** Update shift-dependent labels/active state without rebuilding the whole keyboard. */
    private fun refreshShift() {
        val shifted = isShifted
        for (key in letterKeyViews) {
            val c = key.tag as? String ?: continue
            val label = letterLabel(c, shifted)
            key.updateLabel(label)
            val digitIndex = LETTER_ROW1.indexOf(c)
            val digit = if (digitIndex >= 0) NUMBERS[digitIndex].toString() else null
            key.contentDescription = letterDescription(label, digit)
        }
        val p = palette()
        shiftKeyView?.let { key ->
            // Shift changes without rebuilding the key, so update its surface
            // as well as its icon; otherwise the active icon can lose contrast.
            key.keyColors = if (shifted) p.accent to p.accentPressed else p.wideKey to p.wideKeyPressed
            key.borderColor = p.wideKeyBorder
            key.activeBorderColor = key.borderColor
            key.active = shifted
            key.updateTextColor(if (shifted) p.onAccent else p.keyText)
        }
    }

    /** Keep numeric/date/phone fields on their numeric page after each digit. */
    private fun returnToLettersIfNeeded() {
        if (!KeyboardUiState.returnToLetters(page == Page.LETTERS, editorPolicy.numeric)) return
        page = Page.LETTERS
        symbolAlt = false
        rebuild()
    }

    private fun pressEnter() {
        preserveLiveTextBeforeTyping()
        val ic = currentInputConnection ?: return
        val word = composition.displayed.takeIf { composition.active }
        finishComposition()
        if (word != null && wordEligible) learnToken(Prediction(word), false, committedTail + word)
        resetLearningContext()
        committedTail = ""; candidateSnapshot = null; predictions = emptyList()
        if (!sendDefaultEditorAction(true)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    /** Capitalize after a sentence boundary, never in Bangla or sensitive fields. */
    private fun maybeAutoCapitalize() {
        if (isShifted || !editorPolicy.suggestions || effectiveLanguage != KeyboardLanguage.ENGLISH || page != Page.LETTERS) return
        val before = currentInputConnection?.let { readBeforeCursor(it, 2) } ?: return
        if (before.length >= 2 && before.last() == ' ' && before[before.length - 2] in ".!?") {
            shiftMode = autoCapitalizeMode()
            refreshShift()
        }
    }

    // endregion

    // region Language, feedback, prefs, theme

    private fun switchLanguage() {
        if (voiceState != VoiceState.IDLE) {
            Toast.makeText(this, "Finish voice input before switching languages.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!editorPolicy.phonetic) {
            Toast.makeText(this, "English input is used for this field.", Toast.LENGTH_SHORT).show()
            return
        }
        val next = keyboardLanguage.next()
        if (next == KeyboardLanguage.BANGLA && phoneticEngine == null) {
            Toast.makeText(this, "Bangla typing is temporarily unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        finishComposition()
        keyboardLanguage = next
        saveLanguage()
        shiftMode = ShiftMode.OFF
        typingMode = false
        syncSystemSubtype(next)
        rebuild()
    }

    private fun saveLanguage() {
        val code = keyboardLanguage.code
        SettingsRepository.get(this).updateBlocking { it.copy(language = code) }
    }

    /** Keep Android's selected subtype in sync when the platform permits it. */
    @Suppress("DEPRECATION")
    private fun syncSystemSubtype(language: KeyboardLanguage) {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val info = imm.enabledInputMethodList.firstOrNull {
                it.serviceInfo.packageName == packageName && it.serviceInfo.name == KeyboardService::class.java.name
            } ?: return
            val subtype = (0 until info.subtypeCount).asSequence().map { info.getSubtypeAt(it) }
                .firstOrNull { KeyboardLanguage.fromCode(it.locale) == language } ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                switchInputMethod(info.id, subtype)
            } else {
                val token = window?.window?.attributes?.token ?: return
                imm.setInputMethodAndSubtype(token, info.id, subtype)
            }
        } catch (t: Throwable) {
            // Internal switching still works if an OEM refuses a subtype change.
            Log.w(TAG, "Could not synchronize the system language subtype", t)
        }
    }

    private fun onKeyFeedback(key: View) {
        if (hapticsEnabled) {
            key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        if (soundEnabled) {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            playKeyClick(audio)
        }
    }

    @Suppress("DEPRECATION")
    private fun playKeyClick(audio: AudioManager) {
        audio.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.3f)
    }

    /**
     * Opens the native AI screen (keys, models, the failover chain). It lives
     * in the same package and process as this IME, so what it saves is
     * guaranteed to be what [loadAiConfig] reads.
     */
    private fun openAiSettings() {
        try {
            startActivity(
                Intent(this, AiSettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            Log.e(TAG, "openAiSettings failed", t)
        }
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        handler.postDelayed(backspaceRepeat, BACKSPACE_START_MS)
    }

    private fun stopBackspaceRepeat() {
        handler.removeCallbacks(backspaceRepeat)
    }

    /** Read the same native repository used by both settings entry points. */
    private fun loadPrefs() {
        try {
            val prefs = SettingsRepository.get(this).current()
            applyClipboardSettings(prefs)
            hapticsEnabled = prefs.haptics
            soundEnabled = prefs.sound
            themeMode = prefs.theme
            voiceMode = prefs.voiceMode
            keyboardLanguage = KeyboardLanguage.fromCode(prefs.language)
            Log.d(TAG, "prefs: haptics=$hapticsEnabled sound=$soundEnabled theme=$themeMode lang=$keyboardLanguage")
        } catch (t: Throwable) {
            Log.e(TAG, "loadPrefs failed", t)
        }
    }

    private fun palette(): Palette {
        val night = when (themeMode) {
            "light" -> false
            "dark" -> true
            else -> (resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        return if (night) Palette.dark else Palette.light
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()
    private fun referencePx(value: Int): Int {
        val metrics = resources.displayMetrics
        val width = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            minOf(metrics.widthPixels.toFloat(), 360 * metrics.density) else metrics.widthPixels.toFloat()
        return (value * width / 706f).roundToInt()
    }
    private fun referenceDp(value: Int): Float = referencePx(value) / resources.displayMetrics.density
    private val KEY_ROW_DP get() = referenceDp(84)
    private val NUMBER_ROW_DP get() = referenceDp(79)
    private val BOTTOM_ROW_DP get() = referenceDp(84)
    private val TOOLBAR_ROW_DP get() = referenceDp(76)
    private val ROW_GAP_DP = 0f
    private val KEY_MARGIN_DP get() = referenceDp(4)

    // endregion

    companion object {
        const val TAG = "OneLitonIME"

        const val kPrefHaptics = "haptics"
        const val kPrefSound = "sound"
        const val kPrefTheme = "theme"
        const val kPrefLanguage = "ime_language"

        /* Voice AI config (the chain plus the failover knobs) lives in
         * [AiConfigStore]; the legacy `gemini_api_key` / `gemini_models` prefs
         * and `gemini_keys.txt` are its migration sources and mirrors. */

        const val VOICE_MAX_MS = 3 * 60 * 1000L
        const val TRANSCRIBE_PROMPT =
            "Transcribe the speech in this audio exactly as spoken. Return only the " +
                "transcript text — no explanations, labels, timestamps or language names. " +
                "Keep the original language of the speech."

        const val KEY_CORNER_RADIUS_DP = 7f
        const val KEY_CORNER_RADIUS_FN_DP = 8f
        const val KEY_VERTICAL_INSET_DP = 4
        const val BREATH_BAR_DP = 48
        const val NAVIGATION_GAP_DP = 8
        private const val CONTEXT_LIMIT = 192
        const val BACKSPACE_START_MS = 400L
        const val BACKSPACE_REPEAT_MS = 55L

        private enum class Page { LETTERS, SYMBOLS_1, SYMBOLS_2 }
        private enum class Panel { KEYS, CLIPBOARD, EMOJI }
        private enum class VoiceState { IDLE, RECORDING, TRANSCRIBING }
    }
}
