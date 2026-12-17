package com.example.keyboard

import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/** Actual WebSocket protocol over loopback; no real provider key or audio inference. */
internal class LocalLiveServer : AutoCloseable {
    private val server = MockWebServer()
    val audioChunks = AtomicInteger()
    val connections = AtomicInteger()
    val ended = AtomicInteger()
    val baseUrl: String get() = server.url("/v1beta").toString()
    init {
        repeat(6) {
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = JSONObject(text)
                    if (message.has("setup")) {
                        connections.incrementAndGet()
                        webSocket.send("""{"setupComplete":{}}""")
                    }
                    val input = message.optJSONObject("realtimeInput")
                    if (input?.has("audio") == true && audioChunks.incrementAndGet() % 3 == 0) {
                        webSocket.send("""{"serverContent":{"interimInputTranscription":{"text":"আমি বাংলা"}}}""")
                    }
                    if (input?.has("activityEnd") == true) {
                        ended.incrementAndGet()
                        webSocket.send("""{"serverContent":{"inputTranscription":{"text":"আমি বাংলা বলি"},"turnComplete":true}}""")
                    }
                }
            }))
        }
        server.start()
    }
    override fun close() { server.close() }
}
