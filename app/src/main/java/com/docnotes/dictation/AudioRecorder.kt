package com.docnotes.dictation

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.docnotes.whisper.WhisperEngine
import java.util.concurrent.atomic.AtomicBoolean

/** 16 kHz mono float capture on a dedicated thread. Frames are 100 ms. */
class AudioRecorder(private val onFrame: (FloatArray) -> Unit) {
    private val running = AtomicBoolean(false)
    @Volatile var paused = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null

    @SuppressLint("MissingPermission") // checked by the caller
    fun start() {
        val rate = WhisperEngine.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
            maxOf(minBuf, rate * 4 * 2),
        )
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
        record = rec
        running.set(true)
        rec.startRecording()
        thread = Thread({
            val frame = FloatArray(rate / 10)
            while (running.get()) {
                var off = 0
                while (off < frame.size && running.get()) {
                    val n = rec.read(frame, off, frame.size - off, AudioRecord.READ_BLOCKING)
                    if (n < 0) { running.set(false); break }
                    off += n
                }
                if (off == frame.size && !paused) onFrame(frame.copyOf())
            }
        }, "audio-capture").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    fun stop() {
        running.set(false)
        thread?.join(1000)
        thread = null
        record?.run { runCatching { stop() }; release() }
        record = null
    }
}
