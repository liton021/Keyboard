package com.example.keyboard

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Dedicated Transcribe Live protocol. No generateContent prompt or thinking. */
internal object GeminiLiveClient {
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS).build()

    fun connect(backend: AiBackend, preview: (String) -> Unit = {}): Session {
        if (backend.apiKey.isBlank()) throw AiCallException(AiErrorKind.AUTH, "No API key set")
        return Session(backend, preview)
    }

    fun ping(backend: AiBackend): String = connect(backend).use { it.awaitReady(); "Live connection ready" }

    /** A failed live attempt can replay the same local recording to the next AI. */
    fun transcribe(backend: AiBackend, base64: String, mime: String, isCancelled: () -> Boolean = { false }): String {
        if (mime != "audio/wav") throw AiCallException(AiErrorKind.BAD_REQUEST, "Live transcription needs PCM WAV audio")
        val pcm = try { PcmWav.samples(base64.decodeBase64()?.toByteArray() ?: byteArrayOf()) }
        catch (_: IllegalArgumentException) { throw AiCallException(AiErrorKind.BAD_REQUEST, "Invalid PCM WAV recording") }
        return connect(backend).use { session ->
            session.awaitReady(isCancelled)
            var offset = 0
            while (offset < pcm.size) {
                if (isCancelled()) throw AiCallException(AiErrorKind.CANCELLED, "Live transcription cancelled")
                val end = (offset + 3_200).coerceAtMost(pcm.size)
                session.sendPcm(pcm.copyOfRange(offset, end))
                offset = end
            }
            session.finishAudio()
            session.awaitTranscript(isCancelled)
        }
    }

    class Session internal constructor(backend: AiBackend, private val preview: (String) -> Unit) : AutoCloseable {
        private val ready = CountDownLatch(1)
        private val done = CountDownLatch(1)
        private val lock = Any()
        private var connected = false
        private var finishing = false
        private var closed = false
        private var failure: AiCallException? = null
        private val transcript = StringBuilder()
        private val pending = ArrayDeque<ByteArray>()
        private var pendingBytes = 0
        private val socket: WebSocket

        val isReady: Boolean get() = synchronized(lock) { connected && failure == null && !closed }
        val hasFailed: Boolean get() = synchronized(lock) { failure != null }

        init {
            require(backend.isLiveTranscription)
            val base = backend.resolvedBaseUrl.toHttpUrl()
            // OkHttp upgrades http(s) to ws(s). Never include this URL, provider
            // payloads, API keys, or spoken text in logs or exception messages.
            val url = base.newBuilder().encodedPath("/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
                .query(null).addQueryParameter("key", backend.apiKey).build()
            val setup = JSONObject().put("setup", JSONObject()
                .put("model", "models/${backend.model}")
                .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT")))
                .put("inputAudioTranscription", JSONObject().put("mode", "VERBATIM").put("languageCodes", JSONArray()))
                .put("realtimeInputConfig", JSONObject().put("automaticActivityDetection", JSONObject().put("disabled", true))))
            socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(setup.toString()) }
                override fun onMessage(webSocket: WebSocket, text: String) = receive(webSocket, text)
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) = receive(webSocket, bytes.utf8())
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    fail(AiCallException(response?.code?.let(AiErrorKind::fromHttpStatus) ?: AiErrorKind.NETWORK,
                        response?.code?.let { "Live connection rejected (HTTP $it)" } ?: "Live connection interrupted"))
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (done.count != 0L) fail(AiCallException(AiErrorKind.NETWORK, "Live connection closed ($code)"))
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
            })
        }

        private fun receive(webSocket: WebSocket, text: String) {
            try {
                val root = JSONObject(text)
                synchronized(lock) {
                    if (closed || failure != null) return
                    root.optJSONObject("error")?.let {
                        fail(AiCallException(AiErrorKind.fromHttpStatus(it.optInt("code", 500)), "Live transcription request rejected"))
                        return
                    }
                    if (root.has("setupComplete") || root.has("setup_complete")) {
                        connected = true
                        webSocket.send("""{"realtimeInput":{"activityStart":{}}}""")
                        while (pending.isNotEmpty()) writeAudio(webSocket, pending.removeFirst())
                        pendingBytes = 0
                        if (finishing) webSocket.send("""{"realtimeInput":{"activityEnd":{}}}""")
                        ready.countDown()
                    }
                    val content = root.optJSONObject("serverContent") ?: root.optJSONObject("server_content") ?: return
                    val final = content.optJSONObject("inputTranscription") ?: content.optJSONObject("input_transcription")
                    if (final != null) {
                        transcript.append(final.optString("text", ""))
                        preview(transcript.toString())
                    }
                    val interim = content.optJSONObject("interimInputTranscription") ?: content.optJSONObject("interim_input_transcription")
                    if (interim != null) preview(transcript.toString() + interim.optString("text", ""))
                    if (finishing && (content.optBoolean("turnComplete") || content.optBoolean("turn_complete") ||
                            content.optBoolean("generationComplete") || content.optBoolean("generation_complete"))) {
                        done.countDown()
                    }
                }
            } catch (_: Exception) { fail(AiCallException(AiErrorKind.SERVER, "Invalid live transcription response")) }
        }

        private fun await(latch: CountDownLatch, seconds: Long, isCancelled: () -> Boolean): Boolean {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
            while (latch.count != 0L) {
                if (isCancelled()) { close(); throw cancelled() }
                if (System.nanoTime() >= deadline) return false
                latch.await(100, TimeUnit.MILLISECONDS)
            }
            if (isCancelled()) { close(); throw cancelled() }
            return true
        }

        fun awaitReady(isCancelled: () -> Boolean = { false }) {
            if (!await(ready, 15, isCancelled)) fail(AiCallException(AiErrorKind.TIMEOUT, "Live connection timed out"))
            synchronized(lock) { failure?.let { throw it }; if (closed) throw cancelled() }
        }

        fun sendPcm(bytes: ByteArray) = synchronized(lock) {
            if (closed || failure != null || finishing) return@synchronized
            if (!connected) {
                if (pendingBytes + bytes.size > PcmWav.BYTES_PER_SECOND * 16) {
                    fail(AiCallException(AiErrorKind.TIMEOUT, "Live connection did not become ready"))
                } else { pending.addLast(bytes.copyOf()); pendingBytes += bytes.size }
            } else writeAudio(socket, bytes)
        }

        private fun writeAudio(webSocket: WebSocket, bytes: ByteArray) {
            // Bound the queue so a stalled network cannot grow memory forever.
            if (webSocket.queueSize() > 12_000_000 || !webSocket.send(JSONObject().put("realtimeInput", JSONObject()
                    .put("audio", JSONObject().put("mimeType", "audio/pcm;rate=16000")
                        .put("data", bytes.toByteString().base64()))).toString())) {
                fail(AiCallException(AiErrorKind.NETWORK, "Live audio upload interrupted"))
            }
        }

        fun finishAudio() = synchronized(lock) {
            if (closed || failure != null || finishing) return@synchronized
            finishing = true
            if (connected) socket.send("""{"realtimeInput":{"activityEnd":{}}}""")
        }

        fun awaitTranscript(isCancelled: () -> Boolean = { false }): String {
            if (!await(done, 90, isCancelled)) fail(AiCallException(AiErrorKind.TIMEOUT, "Live transcription timed out"))
            return synchronized(lock) {
                failure?.let { throw it }
                if (closed) throw cancelled()
                transcript.toString().trim().ifEmpty { throw AiCallException(AiErrorKind.EMPTY_REPLY, "No speech was transcribed") }
            }
        }

        private fun fail(error: AiCallException) = synchronized(lock) {
            if (!closed && failure == null) failure = error
            pending.clear(); pendingBytes = 0
            ready.countDown(); done.countDown()
        }

        override fun close() = synchronized(lock) {
            closed = true
            pending.clear(); pendingBytes = 0
            ready.countDown(); done.countDown()
            socket.cancel()
        }

        private fun cancelled() = AiCallException(AiErrorKind.CANCELLED, "Live transcription cancelled")
    }
}
