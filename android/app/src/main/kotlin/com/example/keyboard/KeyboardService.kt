package com.example.keyboard

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView

/**
 * OneLiton Keyboard — the system IME, Gboard-2026 style.
 *
 * Layout:
 *  - top toolbar: apps / clipboard / sticker / settings / keyboards / mic
 *  - letters: QWERTY with number superscripts (q¹ w² … p⁰)
 *  - symbols: two pages (1234 page included) + "=<\" alternate set
 *  - bottom row: ?123 · emoji · globe · "English" space · . · return icon
 *  - breathing strip below the keys (space for the system IME switcher)
 */
class KeyboardService : InputMethodService() {

    private val handler = Handler(Looper.getMainLooper())

    private var container: LinearLayout? = null
    private var enterKey: KeyView? = null

    private var isShifted = false
    private var oneShotShift = false
    private var symbolAlt = false
    private var page = Page.LETTERS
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
                setPadding(dp(8), dp(6), dp(8), dp(10))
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
        val numeric = inputClass == InputType.TYPE_CLASS_NUMBER ||
            inputClass == InputType.TYPE_CLASS_DATETIME
        passwordField =
            (type and InputType.TYPE_MASK_VARIATION) ==
                InputType.TYPE_TEXT_VARIATION_PASSWORD
        isShifted = false
        oneShotShift = false
        symbolAlt = false
        page = if (numeric) Page.SYMBOLS_1 else Page.LETTERS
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
        root.addView(toolbarRow())
        when (page) {
            Page.LETTERS -> {
                root.addView(letterRow1())
                root.addView(letterRow2())
                root.addView(letterRow3())
                root.addView(bottomRowLetters())
            }
            Page.SYMBOLS_1 -> {
                root.addView(symbolRow1())
                root.addView(if (symbolAlt) altSymbolRow2() else symbolRow2())
                root.addView(symbolRow3())
                root.addView(bottomRowSymbols("1234"))
            }
            Page.SYMBOLS_2 -> {
                root.addView(symbols2Row1())
                root.addView(symbols2Row2())
                root.addView(symbols2Row3())
                root.addView(bottomRowSymbols("123"))
            }
        }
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

    private fun toolbarRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(TOOLBAR_ROW_DP)
            ).apply { bottomMargin = dp(ROW_GAP_DP) }
        }
        val actions: List<Pair<Int, (() -> Unit)?>> = listOf(
            R.drawable.ic_apps to null,
            R.drawable.ic_clipboard to null,
            R.drawable.ic_sticker to null,
            R.drawable.ic_settings to { openAppSettings() },
            R.drawable.ic_keyboard to null,
            R.drawable.ic_keyboard to null
        )
        for ((icon, action) in actions) {
            row.addView(
                makeKey(weight = 1f, rowHeightDp = TOOLBAR_ROW_DP, flat = true, iconRes = icon, onClick = action)
            )
        }
        row.addView(Space(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 0.8f)
        })
        row.addView(
            makeKey(
                weight = 1f,
                rowHeightDp = TOOLBAR_ROW_DP,
                flat = true,
                iconRes = R.drawable.ic_mic,
                onClick = { Log.d(TAG, "mic: voice input not implemented yet") }
            )
        )
        return row
    }

    private fun letterRow1(): LinearLayout =
        rowOf(*LETTER_ROW1.indices.map { i -> letterKey(LETTER_ROW1[i].toString(), NUMBERS[i].toString()) }.toTypedArray())

    private fun letterRow2(): LinearLayout =
        rowOf(spacer(0.2f), *LETTER_ROW2.map { c -> letterKey(c.toString(), null) }.toTypedArray())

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
        return rowOf(altKey, *rest)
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
        return rowOf(altKey, *rest)
    }

    private fun bottomRowLetters(): LinearLayout {
        val mode = makeKey(weight = 1.3f, wide = true, label = "?123", sp = 13f, bold = true, rowHeightDp = BOTTOM_ROW_DP) {
            page = Page.SYMBOLS_1
            symbolAlt = false
            rebuild()
        }
        val emoji = makeKey(weight = 1f, wide = true, iconRes = R.drawable.ic_sticker, rowHeightDp = BOTTOM_ROW_DP) {
            Log.d(TAG, "emoji page: not implemented yet")
        }
        val globe = makeKey(weight = 1f, wide = true, iconRes = R.drawable.ic_globe, rowHeightDp = BOTTOM_ROW_DP) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showInputMethodPicker()
        }
        val space = makeKey(weight = 3f, label = "English", sp = 13f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(" ")
        }
        val dot = makeKey(weight = 1f, wide = true, label = ".", sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(".")
        }
        enterKey = makeKey(weight = 1.5f, wide = true, iconRes = R.drawable.ic_enter, rowHeightDp = BOTTOM_ROW_DP) {
            pressEnter()
        }
        return rowOf(mode, emoji, globe, space, dot, enterKey!!, heightDp = BOTTOM_ROW_DP)
    }

    private fun bottomRowSymbols(pageTarget: String): LinearLayout {
        val abc = makeKey(weight = 1.3f, wide = true, label = "ABC", sp = 13f, bold = true, rowHeightDp = BOTTOM_ROW_DP) {
            page = Page.LETTERS
            symbolAlt = false
            rebuild()
        }
        val comma = makeKey(weight = 1f, wide = true, label = ",", sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(",")
        }
        val pageKey = makeKey(weight = 1f, wide = true, label = pageTarget, sp = 11f, bold = true, rowHeightDp = BOTTOM_ROW_DP) {
            page = if (page == Page.SYMBOLS_1) Page.SYMBOLS_2 else Page.SYMBOLS_1
            symbolAlt = false
            rebuild()
        }
        val space = makeKey(weight = 3f, label = "English", sp = 13f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(" ")
        }
        val dot = makeKey(weight = 1f, wide = true, label = ".", sp = 22f, rowHeightDp = BOTTOM_ROW_DP) {
            commitRaw(".")
        }
        enterKey = makeKey(weight = 1.5f, wide = true, iconRes = R.drawable.ic_enter, rowHeightDp = BOTTOM_ROW_DP) {
            pressEnter()
        }
        return rowOf(abc, comma, pageKey, space, dot, enterKey!!, heightDp = BOTTOM_ROW_DP)
    }

    private fun letterKey(c: String, superDigit: String?): KeyView {
        val key = makeKey(weight = 1f, label = c, superScript = superDigit) { commitChar(c) }
        if (superDigit != null) {
            // Gboard-style: tap = letter, long-press = the superscript number
            key.setOnLongClickListener {
                commitRaw(superDigit)
                true
            }
        }
        return key
    }

    private fun shiftKey(): KeyView =
        makeKey(weight = 1.5f, wide = true, active = isShifted, iconRes = R.drawable.ic_shift) {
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
        val key = makeKey(weight = 1.5f, wide = true, iconRes = R.drawable.ic_backspace) {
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

    private fun symbols(s: String): Array<KeyView> =
        s.split(" ").map { symbolKey(it) }.toTypedArray()

    private fun symbolKey(c: String): KeyView =
        makeKey(weight = 1f, label = c, sp = 18f) { commitRaw(c) }

    private fun makeKey(
        weight: Float,
        rowHeightDp: Int = KEY_ROW_DP,
        wide: Boolean = false,
        flat: Boolean = false,
        active: Boolean = false,
        label: String = "",
        sp: Float = 20f,
        bold: Boolean = false,
        superScript: String? = null,
        iconRes: Int = 0,
        iconDp: Int = 22,
        onClick: (() -> Unit)? = null
    ): KeyView {
        val p = palette()
        val key = KeyView(this).apply {
            keyColors = when {
                flat -> 0x00000000 to p.wideKeyPressed
                wide -> p.wideKey to p.wideKeyPressed
                else -> p.key to p.keyPressed
            }
            this.active = active
            cornerRadiusDp = 16f
            layoutParams = LinearLayout.LayoutParams(0, dp(rowHeightDp), weight).apply {
                // visible gaps between keys, Gboard-style
                leftMargin = dp(KEY_MARGIN_DP)
                rightMargin = dp(KEY_MARGIN_DP)
            }
        }
        key.setContent(
            label = label,
            sp = sp,
            bold = bold,
            superScript = superScript,
            iconRes = iconRes,
            iconDp = iconDp,
            labelColor = p.keyText,
            superColor = p.superColor
        )
        key.setOnClickListener {
            if (onClick == null) return@setOnClickListener
            onKeyFeedback(key)
            onClick()
        }
        return key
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
        Log.d(TAG, "commit raw '$text'")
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
        if (isShifted || passwordField || page != Page.LETTERS) return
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

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            Log.e(TAG, "openAppSettings failed", t)
        }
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
        const val TOOLBAR_ROW_DP = 44
        const val ROW_GAP_DP = 4
        const val KEY_MARGIN_DP = 2
        const val BREATH_BAR_DP = 36
        const val BACKSPACE_START_MS = 400L
        const val BACKSPACE_REPEAT_MS = 55L

        private const val LETTER_ROW1 = "qwertyuiop"
        private const val LETTER_ROW2 = "asdfghjkl"
        private const val LETTER_ROW3 = "zxcvbnm"
        private const val NUMBERS = "1234567890"

        private enum class Page { LETTERS, SYMBOLS_1, SYMBOLS_2 }
    }
}
