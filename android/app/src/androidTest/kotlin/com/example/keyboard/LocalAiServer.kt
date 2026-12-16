package com.example.keyboard

import java.net.ServerSocket
import java.net.SocketException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** Minimal loopback HTTP fixture on the emulator, only in the test APK. */
internal class LocalAiServer(private val statuses: List<Int>) : AutoCloseable {
    private val socket = ServerSocket(0)
    val requests = Collections.synchronizedList(mutableListOf<String>())
    val count = AtomicInteger()
    val baseUrl = "http://127.0.0.1:${socket.localPort}/v1beta"
    private val worker = Thread {
        try {
            while (!socket.isClosed) socket.accept().use { client ->
                client.soTimeout = 10_000
                val input = client.getInputStream().buffered()
                fun line(): String {
                    val out = StringBuilder()
                    while (true) {
                        val byte = input.read()
                        if (byte < 0 || byte == 10) break
                        if (byte != 13) out.append(byte.toChar())
                    }
                    return out.toString()
                }
                val requestLine = line()
                var length = 0
                while (true) {
                    val header = line()
                    if (header.isEmpty()) break
                    if (header.startsWith("Content-Length:", true)) length = header.substringAfter(':').trim().toInt()
                }
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val got = input.read(body, read, length - read)
                    if (got < 0) break
                    read += got
                }
                requests.add(requestLine + "\n" + String(body, 0, read, Charsets.UTF_8))
                val index = count.getAndIncrement()
                val status = statuses.getOrElse(index) { statuses.last() }
                val response = if (status == 200) """{"candidates":[{"content":{"parts":[{"text":"আমি বাংলা বলি"}]}}]}"""
                    else """{"error":{"message":"mock provider unavailable"}}"""
                val bytes = response.toByteArray(Charsets.UTF_8)
                client.getOutputStream().apply {
                    write("HTTP/1.1 $status Test\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
            }
        } catch (_: SocketException) { /* closed by the test */ }
    }.apply { isDaemon = true; start() }
    override fun close() { socket.close(); worker.join(1_000) }
}
