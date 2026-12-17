package com.example.keyboard

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Our replay buffer is always mono, 16 kHz, 16-bit little-endian PCM. */
internal object PcmWav {
    const val SAMPLE_RATE = 16_000
    const val BYTES_PER_SECOND = SAMPLE_RATE * 2

    fun header(bytes: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(bytes + 36); put("WAVEfmt ".toByteArray())
        putInt(16); putShort(1); putShort(1); putInt(SAMPLE_RATE); putInt(BYTES_PER_SECOND)
        putShort(2); putShort(16); put("data".toByteArray()); putInt(bytes)
    }.array()

    fun samples(wav: ByteArray): ByteArray {
        require(wav.size >= 44 && String(wav, 0, 4) == "RIFF" && String(wav, 8, 4) == "WAVE") { "Expected PCM WAV audio" }
        val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var formatOk = false
        while (offset + 8 <= wav.size) {
            val size = buffer.getInt(offset + 4)
            require(size >= 0 && size <= wav.size - offset - 8) { "Invalid WAV chunk" }
            val type = String(wav, offset, 4)
            val start = offset + 8
            if (type == "fmt " && size >= 16) {
                formatOk = buffer.getShort(start).toInt() == 1 && buffer.getShort(start + 2).toInt() == 1 &&
                    buffer.getInt(start + 4) == SAMPLE_RATE && buffer.getShort(start + 14).toInt() == 16
            }
            if (type == "data") {
                require(formatOk && size % 2 == 0) { "Live transcription requires mono 16 kHz PCM" }
                return wav.copyOfRange(start, start + size)
            }
            offset = start + size + size % 2
        }
        throw IllegalArgumentException("WAV has no PCM data")
    }
}
