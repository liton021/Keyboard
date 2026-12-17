package com.example.keyboard

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class GeminiLiveClientTest {
    private fun backend(server: MockWebServer, model: String = "gemini-3.5-transcribe-live") = AiBackend(
        "live", "Live", AiKind.GEMINI, model, "test-key", server.url("/v1beta").toString(),
    )

    @Test fun streamsPcmWithManualBoundariesAndUsesOnlyFinalTranscripts() {
        MockWebServer().use { server ->
            val received = LinkedBlockingQueue<JSONObject>()
            val previews = LinkedBlockingQueue<String>()
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = JSONObject(text)
                    received.put(message)
                    when {
                        message.has("setup") -> webSocket.send("""{"setupComplete":{}}""")
                        message.optJSONObject("realtimeInput")?.has("audio") == true ->
                            webSocket.send("""{"serverContent":{"interimInputTranscription":{"text":"temporary"}}}""")
                        message.optJSONObject("realtimeInput")?.has("activityEnd") == true -> {
                            webSocket.send("""{"serverContent":{"inputTranscription":{"text":"আমি বাংলা"}}}""")
                            webSocket.send("""{"serverContent":{"inputTranscription":{"text":" বলি"},"turnComplete":true}}""")
                        }
                    }
                }
            }))
            GeminiLiveClient.connect(backend(server), { previews.offer(it) }).use { session ->
                // Audio arriving before setup acknowledgement must be retained.
                session.sendPcm(byteArrayOf(0, 1, 2, 3))
                session.awaitReady()
                session.finishAudio()
                assertEquals("আমি বাংলা বলি", session.awaitTranscript())
            }
            val setup = received.poll(3, TimeUnit.SECONDS).getJSONObject("setup")
            assertEquals("models/gemini-3.5-transcribe-live", setup.getString("model"))
            assertEquals("VERBATIM", setup.getJSONObject("inputAudioTranscription").getString("mode"))
            assertTrue(setup.getJSONObject("realtimeInputConfig").getJSONObject("automaticActivityDetection").getBoolean("disabled"))
            assertFalse(setup.getJSONObject("generationConfig").has("thinkingConfig"))
            assertTrue(received.poll(3, TimeUnit.SECONDS).getJSONObject("realtimeInput").has("activityStart"))
            val audio = received.poll(3, TimeUnit.SECONDS).getJSONObject("realtimeInput").getJSONObject("audio")
            assertEquals("audio/pcm;rate=16000", audio.getString("mimeType"))
            assertEquals("AAECAw==", audio.getString("data"))
            assertTrue(received.poll(3, TimeUnit.SECONDS).getJSONObject("realtimeInput").has("activityEnd"))
            assertTrue(previews.contains("temporary"))
            val request = server.takeRequest()
            assertEquals("/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=test-key", request.path)
        }
    }

    @Test fun aLiveHandshakeNeedsNoFakeTextPrompt() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (JSONObject(text).has("setup")) webSocket.send("""{"setupComplete":{}}""")
                }
            }))
            assertEquals("Live connection ready", AiClient.ping(backend(server, "gemini-transcribe-live-1")))
        }
    }

    @Test fun stableLiveAcceptsGenerationCompleteWithoutWaitingForTurnComplete() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = JSONObject(text)
                    if (message.has("setup")) webSocket.send("""{"setupComplete":{}}""")
                    if (message.optJSONObject("realtimeInput")?.has("activityEnd") == true) {
                        webSocket.send("""{"server_content":{"input_transcription":{"text":"বাংলা"},"generation_complete":true}}""")
                    }
                }
            }))
            GeminiLiveClient.connect(backend(server, "gemini-transcribe-live-1")).use { session ->
                session.awaitReady()
                session.sendPcm(byteArrayOf(0, 1))
                session.finishAudio()
                assertEquals("বাংলা", session.awaitTranscript())
            }
        }
    }

    @Test fun closedSessionsAndProviderErrorsNeverInsertPartialText() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (JSONObject(text).has("setup")) {
                        webSocket.send("""{"setupComplete":{}}""")
                        webSocket.send("""{"serverContent":{"interimInputTranscription":{"text":"must not commit"}}}""")
                        webSocket.send("""{"error":{"code":429,"message":"private provider detail"}}""")
                    }
                }
            }))
            GeminiLiveClient.connect(backend(server)).use { session ->
                try { session.awaitTranscript(); fail("Provider error expected") }
                catch (error: AiCallException) {
                    assertEquals(AiErrorKind.RATE_LIMIT, error.kind)
                    assertFalse(error.message.orEmpty().contains("private"))
                }
            }
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() { }))
            val cancelled = GeminiLiveClient.connect(backend(server))
            cancelled.close()
            try { cancelled.awaitTranscript(); fail("Cancellation expected") }
            catch (error: AiCallException) { assertEquals(AiErrorKind.CANCELLED, error.kind) }
        }
    }

    @Test fun replayUsesIdenticalPcmAndFallsBackAfterLiveFailures() {
        val pcm = ByteArray(6_400) { ((it / 3_200) * 30 + it % 128).toByte() }
        val wav = PcmWav.header(pcm.size) + pcm
        assertArrayEquals(pcm, PcmWav.samples(wav))
        MockWebServer().use { server ->
            val audioMessages = LinkedBlockingQueue<String>()
            repeat(2) {
                server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val message = JSONObject(text)
                        if (message.has("setup")) webSocket.send("""{"setupComplete":{}}""")
                        val input = message.optJSONObject("realtimeInput")
                        if (input?.has("audio") == true) audioMessages.offer(input.getJSONObject("audio").getString("data"))
                        if (input?.has("activityEnd") == true) webSocket.send("""{"error":{"code":503}}""")
                    }
                }))
            }
            server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"fallback text"}]}}]}"""))
            val live = backend(server)
            val fallback = live.copy(id = "fallback", model = "gemini-3.5-flash-lite")
            val encoded = java.util.Base64.getEncoder().encodeToString(wav)
            val result = AiFailover.run(listOf(live, fallback)) { b ->
                try { AiOutcome.Success(AiClient.complete(b, "transcribe", encoded, "audio/wav"), 1) }
                catch (e: AiCallException) { AiOutcome.Failure(e.kind, e.message.orEmpty(), 1) }
            }
            assertEquals("fallback text", result.text)
            assertEquals(3, result.attempts.size)
            val chunks = (0..3).map { audioMessages.poll(3, TimeUnit.SECONDS).also { assertNotNull(it) } }
            assertEquals(chunks[0], chunks[2])
            assertEquals(chunks[1], chunks[3])
            assertNotEquals(chunks[0], chunks[1])
        }
    }
}
