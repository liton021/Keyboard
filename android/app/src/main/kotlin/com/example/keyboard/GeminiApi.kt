package com.example.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal Gemini (generateContent) client for the BYOK voice feature.
 *
 * One POST per call:
 *   https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent
 *   header: x-goog-api-key: <the user's own key>
 *
 * Audio is passed inline as base64 (a 3-minute Opus recording is ~1 MB,
 * far under the 20 MB request limit, so no Files API upload is needed).
 */
object GeminiApi {

    const val DEFAULT_MODEL_ID = "gemini-3.1-flash-lite"

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"

    /**
     * Runs one generateContent call. [audioBase64] is optional — pass null
     * for a text-only request (used by the settings app's "test key" button).
     * Returns the text of the first candidate, or throws with a message that
     * is safe to show to the user.
     */
    fun generateText(
        apiKey: String,
        modelId: String,
        prompt: String,
        audioBase64: String? = null,
        audioMimeType: String = "audio/ogg"
    ): String {
        val parts = JSONArray()
        if (audioBase64 != null) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", audioMimeType)
                        .put("data", audioBase64)
                )
            )
        }
        parts.put(JSONObject().put("text", prompt))
        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(JSONObject().put("role", "user").put("parts", parts))
            )
            .put("generationConfig", JSONObject().put("temperature", 0.1))

        val conn = URL("$ENDPOINT/$modelId:generateContent")
            .openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", apiKey)
        conn.doOutput = true
        conn.connectTimeout = 30_000
        conn.readTimeout = 120_000
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.use { it.readBytes().decodeToString() } ?: ""
        if (code !in 200..299) {
            val detail = try {
                val err = JSONObject(raw)
                val m = err.optJSONObject("error")?.optString("message")
                if (m.isNullOrBlank()) err.optString("message", "") else m
            } catch (t: Throwable) {
                ""
            }
            throw IllegalStateException("HTTP $code ${detail.trim()}".trim())
        }

        val candidates = try {
            JSONObject(raw).optJSONArray("candidates")
        } catch (t: Throwable) {
            null
        }
        val text = candidates?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.let { arr ->
                (0 until arr.length()).joinToString("") { i ->
                    arr.optJSONObject(i)?.optString("text") ?: ""
                }
            }
        if (text.isNullOrBlank()) {
            throw IllegalStateException("The model returned no text.")
        }
        return text.trim()
    }
}
