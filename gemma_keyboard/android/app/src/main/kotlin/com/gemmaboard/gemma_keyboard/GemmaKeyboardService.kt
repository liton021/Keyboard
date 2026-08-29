package com.gemmaboard.gemma_keyboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.ContextCompat
import io.flutter.embedding.android.FlutterView
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugin.common.MethodChannel
import io.flutter.FlutterInjector

/**
 * GemmaKeyboardService
 *
 * A custom Android InputMethodService that renders its UI with a Flutter engine
 * embedded inside a FlutterView. Communication with the Flutter side is done via
 * a MethodChannel ("gemma_keyboard/text") for text actions and a separate
 * "gemma_keyboard/audio" channel for streaming raw 16 kHz mono PCM audio
 * chunks captured from the microphone.
 *
 * The audio path is owned here because the Flutter engine running inside an
 * InputMethodService does not always have reliable access to AudioRecord from
 * the Dart side; the native side streams chunks in for stability.
 */
class GemmaKeyboardService : InputMethodService() {

    companion object {
        private const val TAG = "GemmaKeyboardService"
        const val TEXT_CHANNEL = "gemma_keyboard/text"
        const val AUDIO_CHANNEL = "gemma_keyboard/audio"
        const val MODE_CHANNEL = "gemma_keyboard/mode"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private lateinit var flutterEngine: FlutterEngine
    private lateinit var flutterView: FlutterView
    private var textChannel: MethodChannel? = null
    private var audioChannel: MethodChannel? = null

    private var audioRecord: AudioRecord? = null
    @Volatile private var isRecording = false
    private var recordThread: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        // Build a Flutter engine dedicated to the keyboard. We run the
        // standard `main` entrypoint (the same one the host app uses)
        // and have the Dart side ask the [MODE_CHANNEL] which widget tree
        // to render. This avoids the need for a second Dart entrypoint
        // (which the AOT tree-shaker would otherwise eliminate) and lets
        // us reuse the host app's code and assets.
        flutterEngine = FlutterEngine(this)
        // Register the mode channel so the Dart side knows it is running
        // inside the IME service.
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, MODE_CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "get" -> result.success("ime")
                    else -> result.notImplemented()
                }
            }
        flutterEngine.dartExecutor.executeDartEntrypoint(
            DartExecutor.DartEntrypoint(
                FlutterInjector.instance().flutterLoader().findAppBundlePath(),
                "main"
            )
        )
    }

    override fun onCreateInputView(): View {
        // Force the IME window to be transparent. Combined with the
        // `fix_fullscreen_background` meta-data and the @style/KeyboardTheme,
        // this stops the system from drawing a black "extract" panel above
        // the keyboard when the host EditText fills the screen.
        window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        )
        // Some Android versions draw a default window background on the IME
        // window; clear it on the decor view too.
        window?.decorView?.setBackgroundColor(android.graphics.Color.TRANSPARENT)

        // Wrap the FlutterView in a FrameLayout anchored to the bottom of
        // the IME window. Without BOTTOM gravity, the FrameLayout sits at
        // the top of the screen and our keyboard renders up there.
        val heightPx = dp(280)
        val container = android.widget.FrameLayout(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                heightPx,
                android.view.Gravity.BOTTOM
            )
            setBackgroundColor(0xFF1B1B1F.toInt())
        }

        flutterView = FlutterView(this).also { v ->
            v.layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
            v.attachToFlutterEngine(flutterEngine)
        }
        container.addView(flutterView)

        // Wire up the method channels after the engine is up.
        textChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, TEXT_CHANNEL)
            .apply { setMethodCallHandler(::onTextMethodCall) }

        audioChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, AUDIO_CHANNEL)
            .apply { setMethodCallHandler(::onAudioMethodCall) }

        return container
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val screenHeight = resources.displayMetrics.heightPixels
        val keyboardHeight = dp(280)
        // The IME window sits on top of the app window. We want the OS
        // to think our visible content starts at (screenHeight - keyboardHeight)
        // and that everything below that line is the keyboard.
        val top = screenHeight - keyboardHeight
        outInsets.contentTopInsets = top
        outInsets.visibleTopInsets = top
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(0, top, resources.displayMetrics.widthPixels, screenHeight)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        textChannel?.invokeMethod("onStartInput", mapOf(
            "hint" to editorInfo?.hintText?.toString(),
            "inputType" to (editorInfo?.inputType ?: 0)
        ))
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        textChannel?.invokeMethod("onFinishInput", null)
    }

    override fun onDestroy() {
        stopAudioCapture()
        textChannel?.setMethodCallHandler(null)
        audioChannel?.setMethodCallHandler(null)
        textChannel = null
        audioChannel = null
        flutterView.detachFromFlutterEngine()
        flutterEngine.destroy()
        super.onDestroy()
    }

    // ---------- Text MethodChannel ----------

    private fun onTextMethodCall(call: io.flutter.plugin.common.MethodCall, result: MethodChannel.Result) {
        val ic: InputConnection? = currentInputConnection
        when (call.method) {
            "commitText" -> {
                val text = call.argument<String>("text") ?: ""
                ic?.commitText(text, 1)
                result.success(null)
            }
            "deleteBackward" -> {
                val count = call.argument<Int>("count") ?: 1
                ic?.deleteSurroundingText(count, 0)
                result.success(null)
            }
            "performEnter" -> {
                ic?.performEditorAction(EditorInfo.IME_ACTION_UNSPECIFIED)
                result.success(null)
            }
            "switchToNextIme" -> {
                val ok = switchToNextInputMethod(false)
                result.success(ok)
            }
            "hideKeyboard" -> {
                requestHideSelf(0)
                result.success(null)
            }
            "getTextBeforeCursor" -> {
                val n = call.argument<Int>("count") ?: 64
                val s = ic?.getTextBeforeCursor(n, 0)?.toString() ?: ""
                result.success(s)
            }
            "getTextAfterCursor" -> {
                val n = call.argument<Int>("count") ?: 64
                val s = ic?.getTextAfterCursor(n, 0)?.toString() ?: ""
                result.success(s)
            }
            else -> result.notImplemented()
        }
    }

    // ---------- Audio MethodChannel ----------

    private fun onAudioMethodCall(call: io.flutter.plugin.common.MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "hasPermission" -> result.success(hasMicPermission())
            "requestPermission" -> {
                // IME services cannot start a permission activity directly. The
                // settings activity handles the request; from here we just report
                // the current state.
                result.success(hasMicPermission())
            }
            "start" -> {
                val started = startAudioCapture()
                result.success(started)
            }
            "stop" -> {
                stopAudioCapture()
                result.success(null)
            }
            else -> result.notImplemented()
        }
    }

    private fun hasMicPermission(): Boolean = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun startAudioCapture(): Boolean {
        if (isRecording) return true
        if (!hasMicPermission()) return false

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBuf <= 0) {
            Log.e(TAG, "Invalid AudioRecord min buffer: $minBuf")
            return false
        }
        val bufSize = minBuf * 2

        val ar = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AUDIO_FORMAT)
                            .setChannelMask(CHANNEL_CONFIG)
                            .build()
                    )
                    .setBufferSizeInBytes(bufSize)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT, bufSize)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Mic permission revoked at runtime", e)
            return false
        }

        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord not initialized")
            ar.release()
            return false
        }
        audioRecord = ar
        isRecording = true
        try { ar.startRecording() } catch (e: IllegalStateException) {
            Log.e(TAG, "startRecording failed", e)
            return false
        }

        recordThread = Thread({
            val buf = ShortArray(minBuf)
            while (isRecording) {
                val n = try { ar.read(buf, 0, buf.size) } catch (e: Exception) { -1 }
                if (n > 0) {
                    // Convert short PCM to little-endian byte buffer for the wire.
                    val bytes = ByteArray(n * 2)
                    for (i in 0 until n) {
                        val v = buf[i].toInt()
                        bytes[i * 2] = (v and 0xff).toByte()
                        bytes[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
                    }
                    // Hop to main thread to send to Flutter.
                    mainHandler.post {
                        audioChannel?.invokeMethod("onAudioChunk", bytes)
                    }
                }
            }
        }, "GemmaKeyboardAudio").also { it.start() }
        return true
    }

    private fun stopAudioCapture() {
        isRecording = false
        try { recordThread?.join(200) } catch (_: InterruptedException) {}
        recordThread = null
        try {
            audioRecord?.stop()
        } catch (_: IllegalStateException) {}
        audioRecord?.release()
        audioRecord = null
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()
}
