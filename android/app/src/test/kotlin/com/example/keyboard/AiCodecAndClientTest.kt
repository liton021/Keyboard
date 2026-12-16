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

    @Test fun connectionTestUsesTextAndReportsAuthenticationFailure() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad key"}}"""))
            try {
                AiClient.ping(backend(server.url("/v1").toString(), AiKind.OPENAI_COMPATIBLE))
                fail("Expected auth error")
            } catch (error: AiCallException) { assertEquals(AiErrorKind.AUTH, error.kind) }
            val request = server.takeRequest()
            assertEquals("Bearer test-key", request.getHeader("Authorization"))
            assertFalse(request.body.readUtf8().contains("input_audio"))
        }
    }
}
