package com.example.keyboard

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AiCodecAndClientTest {
    private fun backend(base: String, kind: AiKind = AiKind.GEMINI) = AiBackend(
        "test", "Test AI", kind, "test-model", "test-key", base,
    )

    @Test fun storedDocumentKeepsEveryFieldAndDefaultsOldRetryCount() {
        val b = backend("https://example.test/v1").copy(
            failures = 3, parkedUntil = 10, lastError = "failed", lastErrorKind = "AUTH",
            lastErrorAt = 11, lastAttemptAt = 12, lastSuccessAt = 13, lastLatencyMs = 14,
        )
        val ai = AiSettings(listOf(b), b.id, attemptsPerBackend = 3, savedAt = 99)
        assertEquals(ai, AiConfigStore.decode(AiConfigStore.encode(ai)))
        assertEquals(2, AiConfigStore.decode("""{"backends":[{"id":"a","model":"m","key":"k"}]}""")!!.attemptsPerBackend)
        assertNull(AiConfigStore.decode("{broken"))
        assertNull(AiConfigStore.decode("[]"))
    }

    @Test fun geminiAudioAndRetriesReuseTheSamePayload() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"unavailable"}}"""))
            server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"আমি বাংলা বলি"}]}}]}"""))
            val b = backend(server.url("/v1beta").toString())
            val result = AiFailover.run(listOf(b)) {
                try { AiOutcome.Success(AiClient.complete(it, "transcribe", "YWJj", "audio/ogg"), 1) }
                catch (e: AiCallException) { AiOutcome.Failure(e.kind, e.message.orEmpty(), 1) }
            }
            assertEquals("আমি বাংলা বলি", result.text)
            assertEquals(2, server.requestCount)
            val first = server.takeRequest()
            val second = server.takeRequest()
            assertEquals(first.body.readUtf8(), second.body.readUtf8())
            assertEquals("test-key", first.getHeader("x-goog-api-key"))
        }
    }

    @Test fun knownGeminiModelsUseTheirLowestThinkingLevelForAudioAndText() {
        val levels = mapOf(
            "gemini-3.1-flash-lite" to "MINIMAL",
            "gemini-3.1-flash-lite-preview" to "MINIMAL",
            "gemini-3.5-flash-lite" to "MINIMAL",
            "gemini-3-flash-preview" to "MINIMAL",
            "gemini-3.6-flash" to "MINIMAL",
            "gemini-3-pro-preview" to "LOW",
            "gemini-3.1-pro-preview" to "LOW",
            "gemini-3.8-flash" to "LOW",
        )
        MockWebServer().use { server ->
            for ((model, level) in levels) {
                val b = backend(server.url("/v1beta").toString()).copy(model = model)
                for (audio in listOf(null, "YWJj")) {
                    server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""))
                    assertEquals("ok", AiClient.complete(b, "transcribe", audio))
                    val request = server.takeRequest()
                    assertEquals("/v1beta/models/$model:generateContent", request.path)
                    val config = JSONObject(request.body.readUtf8()).getJSONObject("generationConfig")
                    val thinking = config.getJSONObject("thinkingConfig")
                    assertEquals(model, level, thinking.getString("thinkingLevel"))
                    assertFalse(thinking.getBoolean("includeThoughts"))
                    assertFalse(thinking.has("thinkingBudget"))
                }
            }
        }
    }

    @Test fun unknownGeminiModelsDoNotReceiveThinkingParameters() {
        MockWebServer().use { server ->
            for (model in listOf("custom-model", "gemini-3.1-flash-lite-image")) {
                server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""))
                val b = backend(server.url("/v1beta").toString()).copy(model = model)
                assertEquals("ok", AiClient.ping(b))
                val config = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("generationConfig")
                assertFalse(model, config.has("thinkingConfig"))
            }
        }
    }

    @Test fun geminiThoughtPartsNeverBecomeTranscriptText() {
        MockWebServer().use { server ->
            val b = backend(server.url("/v1beta").toString()).copy(model = "gemini-3.5-flash-lite")
            server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[
                {"thought":true,"text":"This is an internal thought summary."},
                {"text":"আমি বাংলা"},{"text":" বলি"}
            ]}}]}"""))
            assertEquals("আমি বাংলা বলি", AiClient.complete(b, "transcribe", "YWJj"))
            server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[
                {"thought":true,"text":"No final transcript was generated."}
            ]}}]}"""))
            try {
                AiClient.complete(b, "transcribe", "YWJj")
                fail("A thought summary cannot be inserted as a transcript")
            } catch (error: AiCallException) { assertEquals(AiErrorKind.EMPTY_REPLY, error.kind) }
        }
    }

    @Test fun connectionTestUsesTextAndReportsAuthenticationFailure() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad key"}}"""))
            try {
                AiClient.ping(backend(server.url("/v1").toString(), AiKind.OPENAI_COMPATIBLE))
                fail("Expected auth error")
            } catch (error: AiCallException) { assertEquals(AiErrorKind.AUTH, error.kind) }
            val request = server.takeRequest()
            assertEquals("Bearer test-key", request.getHeader("Authorization"))
            val body = request.body.readUtf8()
            assertFalse(body.contains("input_audio"))
            assertFalse(body.contains("thinkingConfig"))
        }
    }
}
