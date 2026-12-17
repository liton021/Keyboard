package com.example.keyboard

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.RandomAccessFile

/** A bounded local replay file survives a live connection failure until Send. */
internal class PcmVoiceRecorder(
    private val file: File,
    private val audio: (ByteArray) -> Unit,
    private val finished: (File?, Exception?) -> Unit,
) {
    @Volatile private var stopping = false
    @Volatile private var discarded = false

    @SuppressLint("MissingPermission") // The IME checks RECORD_AUDIO before constructing this recorder.
    fun start() {
        Thread({
            var recorder: AudioRecord? = null
            var error: Exception? = null
            try {
                val minimum = AudioRecord.getMinBufferSize(PcmWav.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(minimum > 0) { "PCM microphone format unavailable" }
                val capture = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(PcmWav.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(minimum, 6_400)).build()
                recorder = capture
                check(capture.state == AudioRecord.STATE_INITIALIZED) { "Could not initialize microphone" }
                RandomAccessFile(file, "rw").use { output ->
                    output.setLength(0)
                    output.write(PcmWav.header(0))
                    capture.startRecording()
                    check(capture.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Could not start microphone" }
                    val buffer = ByteArray(3_200)
                    var bytes = 0
                    val limit = PcmWav.BYTES_PER_SECOND * 180
                    while (!stopping && bytes < limit) {
                        val count = capture.read(buffer, 0, minOf(buffer.size, limit - bytes), AudioRecord.READ_BLOCKING)
                        check(count > 0) { "Microphone read failed" }
                        output.write(buffer, 0, count)
                        bytes += count
                        audio(buffer.copyOf(count))
                    }
                    output.seek(0)
                    output.write(PcmWav.header(bytes))
                }
            } catch (e: Exception) { error = e }
            finally {
                try { recorder?.stop() } catch (_: Exception) { }
                try { recorder?.release() } catch (_: Exception) { }
                if (discarded || error != null) file.delete()
                finished(file.takeIf { !discarded && error == null }, error)
            }
        }, "Lipiswar-PcmCapture").start()
    }

    fun stop() { stopping = true }
    fun cancel() { discarded = true; stopping = true }
}
