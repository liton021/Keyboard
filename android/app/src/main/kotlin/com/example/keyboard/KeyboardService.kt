package com.example.keyboard

import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.graphics.Typeface
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView

/**
 * OneLiton Keyboard — the system IME.
 *
 * A compact QWERTY keyboard with:
 *  - letters + symbols/numbers modes (auto-switches for number fields)
 *  - toggle shift, one-shot shift (long-press) and auto-capitalization
 *    after ". ", "! ", "? "
 *  - backspace with long-press auto-repeat
 *  - haptics + optional key sound
 *  - light / dark / system theme
 *
 * Preferences are shared with the Flutter app: [MainActivity]'s Flutter UI
 * writes `haptics`, `sound` and `theme` into the default SharedPreferences
 * file (`<package>_preferences`), which this service re-reads every time the
 * keyboard is (re)created or shown.
 */
class KeyboardService : InputMethodService() {

    private val handler = Handler(Looper.getMainLooper())

    private var container: LinearLayout? = null
    private var enterKey: KeyView? = null

    private var isShifted = false
    private var oneShotShift = false
    private var symbolMode = false
    private var passwordField = false

    private var hapticsEnabled = true
    private var soundEnabled = false
    private var themeMode = "system"

    private val backspaceRepeat = object : Runnable {
        override fun run() {
            currentInputConnection?.deleteSurroundingText(1, 0)
            handler.postDelayed(this, BACKSPACE_REPEAT_MS)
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
    }

    override fun onDestroy() {
        stopBackspaceRepeat()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        Log.d(TAG, "onCreateInputView")
        loadPrefs()
        try {
            container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette().background)
                setPadding(dp(8), dp(8), dp(8), dp(10))
            }
            rebuild()
            return container!!
        } catch (t: Throwable) {
            // Never let a layout bug take down the whole keyboard.
            Log.e(TAG, "onCreateInputView failed — showing fallback view", t)
            container = null
            return TextView(this).apply {
                text = "OneLiton Keyboard failed to start. Check: adb logcat -s OneLitonIME"
                setTextColor(palette().keyText)
                setBackgroundColor(palette().background)
                setPadding(dp(16), dp(24), dp(16), dp(24))
            }
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        Log.d(TAG, "onStartInputView inputType=${info?.inputType} restarting=$restarting")
        loadPrefs()
        val type = info?.inputType ?: 0
        // SDK 35+ moved the input-type constants into android.text.InputType
        // and re-laid-out their bits (TYPE_MASK_CLASS = 0x0f,
        // TYPE_MASK_VARIATION = 0x0ff0) — never hardcode the old values.
        val inputClass = type and InputType.TYPE_MASK_CLASS
        symbolMode =
            inputClass == InputType.TYPE_CLASS_NUMBER ||
                inputClass == InputType.TYPE_CLASS_DATETIME
        passwordField =
            (type and InputType.TYPE_MASK_VARIATION) ==
                InputType.TYPE_TEXT_VARIATION_PASSWORD
        isShifted = false
        oneShotShift = false
        try {
            rebuild()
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

    override fun onFinishInput() {
        super.onFinishInput()
        stopBackspaceRepeat()
    }

    // SDK 35+ stubs mark the parameter @NonNull, so the override must be
    // non-null (a nullable override no longer matches the signature).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rebuild()
    }

    // endregion

    // region Layout

    private fun rebuild() {
        val root = container ?: return
        root.setBackgroundColor(palette().background)
        root.removeAllViews()
        if (symbolMode) {
            root.addView(rowOf(*symbolRow1()))
            root.addView(rowOf(*symbolRow2()))
            root.addView(symbolRow3())
        } else {
            root.addView(rowOf(*letters("QWERTYUIOP").toTypedArray()))
            root.addView(
                rowOf(spacer(0.2f), *letters("ASDFGHJKL").toTypedArray())
            )
            root.addView(
                rowOf(
                    shiftKey(),
                    *letters("ZXCVBNM").toTypedArray(),
                    backspaceKey()
                )
            )
        }
        root.addView(bottomRow())
        // Gboard-style "breathing" strip: keeps the keys off the screen edge
        // and gives the system-drawn IME switcher button (bottom-right, when
        // the device setting shows it) its own strip instead of overlapping
        // the keys — exactly what Gboard's bottom bar does.
        root.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(BREATH_BAR_DP)
            )
        })
    }

    private fun rowOf(
        vararg views: View,
        heightDp: Int = KEY_ROW_DP
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
            ).apply {
                // gap between the main rows, none before the bottom row
                if (heightDp == KEY_ROW_DP) bottomMargin = dp(ROW_GAP_DP)
            }
        }
        views.forEach { row.addView(it) }
        return row
    }

    private fun letters(s: String): List<KeyView> = s.map { letterKey(it.toString()) }

    private fun letterKey(c: String): KeyView =
        makeKey(c, 1f) { commitChar(c) }

    private fun shiftKey(): KeyView =
        makeKey(if (isShifted) "⇪" else "⇧", 1.5f, wide = true) {
            isShifted = !isShifted
            oneShotShift = false
            rebuild()
        }.also { key ->
            key.setOnLongClickListener {
                // one-shot shift: capitalize only the next character
                isShifted = true
                oneShotShift = true
                rebuild()
                true
            }
        }

    private fun backspaceKey(): KeyView {
        val key = makeKey("⌫", 1.5f, wide = true) {
            currentInputConnection?.deleteSurroundingText(1, 0)
        }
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

    private fun symbolRow1(): Array<KeyView> =
        symbols("1234567890")

    private fun symbolRow2(): Array<KeyView> =
        symbols("- : ; ( ) [ ] ! ?")

    private fun symbolRow3(): LinearLayout {
        val abc = makeKey("ABC", 1.6f, wide = true) {
            symbolMode = false
            rebuild()
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(KEY_ROW_DP)
            ).apply { bottomMargin = dp(ROW_GAP_DP) }
            addView(abc)
        }
        symbols("@ . \$ % & * #").forEach { row.addView(it) }
        return row
    }

    private fun symbols(s: String): Array<KeyView> =
        s.split(" ").map { symbolKey(it) }.toTypedArray()

    private fun symbolKey(c: String): KeyView =
        makeKey(c, 1f) { commitRaw(c) }

    private fun bottomRow(): LinearLayout {
        val modeKey =
            makeKey(if (symbolMode) "ABC" else "123", 1.3f, wide = true, rowHeightDp = BOTTOM_ROW_DP) {
                symbolMode = !symbolMode
                rebuild()
            }
        val comma = makeKey(",", 1f, rowHeightDp = BOTTOM_ROW_DP) { commitRaw(",") }
        val space = makeKey(" ", 3f, rowHeightDp = BOTTOM_ROW_DP) { commitRaw(" ") }
        val dot = makeKey(".", 1f, rowHeightDp = BOTTOM_ROW_DP) { commitRaw(".") }
        enterKey = makeKey(enterLabel(), 1.5f, wide = true, rowHeightDp = BOTTOM_ROW_DP) {
            pressEnter()
        }
        return rowOf(modeKey, comma, space, dot, enterKey!!, heightDp = BOTTOM_ROW_DP)
    }

    private fun makeKey(
        label: String,
        weight: Float,
        wide: Boolean = false,
        rowHeightDp: Int = KEY_ROW_DP,
        onClick: (() -> Unit)? = null
    ): KeyView {
        val p = palette()
        val key = KeyView(this).apply {
            text = label
            setTextColor(p.keyText)
            typeface = Typeface.create(
                Typeface.SANS_SERIF,
                if (wide) Typeface.BOLD else Typeface.NORMAL
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (wide) 14f else 20f)
            keyColors =
                if (wide) p.wideKey to p.wideKeyPressed else p.key to p.keyPressed
            cornerRadiusDp = 14f
            layoutParams = LinearLayout.LayoutParams(0, dp(rowHeightDp), weight).apply {
                // visible gaps between keys, Gboard-style
                leftMargin = dp(KEY_MARGIN_DP)
                rightMargin = dp(KEY_MARGIN_DP)
            }
            setPadding(dp(4), 0, dp(4), 0)
        }
        key.setOnClickListener {
            onKeyFeedback(key)
            onClick?.invoke()
        }
        return key
    }

    private fun spacer(weight: Float): Space = Space(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, 1, weight)
    }

    // endregion

    // region Text output

    private fun commitChar(c: String) {
        val ic = currentInputConnection ?: return
        var out = c
        if (isShifted && out.length == 1 && out[0].isLetter()) {
            out = out.uppercase()
        }
        ic.commitText(out, 1)
        Log.d(TAG, "commit '$out'")
        if (oneShotShift) {
            isShifted = false
            oneShotShift = false
            rebuild()
        }
        maybeAutoCapitalize()
    }

    private fun commitRaw(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun pressEnter() {
        val ic = currentInputConnection ?: return
        if (!sendDefaultEditorAction(true)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    /** Capitalize the next letter after ". " / "! " / "? ". */
    private fun maybeAutoCapitalize() {
        if (isShifted || passwordField || symbolMode) return
        val before = currentInputConnection?.getTextBeforeCursor(2, 0)?.toString()
            ?: return
        if (before.length >= 2 &&
            before[before.length - 1] == ' ' &&
            before[before.length - 2] in ".!?"
        ) {
            isShifted = true
            oneShotShift = true
            rebuild()
        }
    }

    private fun enterLabel(): String = when (currentInputEditorInfo?.actionId) {
        EditorInfo.IME_ACTION_GO -> "Go"
        EditorInfo.IME_ACTION_SEARCH -> "Search"
        EditorInfo.IME_ACTION_SEND -> "Send"
        EditorInfo.IME_ACTION_DONE -> "Done"
        EditorInfo.IME_ACTION_NEXT -> "Next"
        EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
        else -> "↵"
    }

    // endregion

    // region Feedback, prefs, theme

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

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        handler.postDelayed(backspaceRepeat, BACKSPACE_START_MS)
    }

    private fun stopBackspaceRepeat() {
        handler.removeCallbacks(backspaceRepeat)
    }

    /** Reads the same prefs the Flutter settings app writes. */
    private fun loadPrefs() {
        try {
            val prefs =
                getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE)
            // The Flutter shared_preferences plugin stores keys with a
            // "flutter." prefix; fall back to the bare key for safety.
            hapticsEnabled =
                prefs.getBoolean("flutter.$kPrefHaptics", prefs.getBoolean(kPrefHaptics, true))
            soundEnabled =
                prefs.getBoolean("flutter.$kPrefSound", prefs.getBoolean(kPrefSound, false))
            themeMode =
                prefs.getString(
                    "flutter.$kPrefTheme",
                    prefs.getString(kPrefTheme, "system") ?: "system"
                ) ?: "system"
            Log.d(TAG, "prefs: haptics=$hapticsEnabled sound=$soundEnabled theme=$themeMode")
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

    // endregion

    companion object {
        const val TAG = "OneLitonIME"

        const val kPrefHaptics = "haptics"
        const val kPrefSound = "sound"
        const val kPrefTheme = "theme"

        const val KEY_ROW_DP = 58
        const val BOTTOM_ROW_DP = 66
        const val ROW_GAP_DP = 4
        const val KEY_MARGIN_DP = 2
        const val BREATH_BAR_DP = 36
        const val BACKSPACE_START_MS = 400L
        const val BACKSPACE_REPEAT_MS = 55L
    }
}
