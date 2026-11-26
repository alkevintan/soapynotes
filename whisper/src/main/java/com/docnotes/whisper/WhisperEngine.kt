package com.docnotes.whisper

import java.io.Closeable
import java.io.File

/**
 * Thin wrapper over whisper.cpp. Not thread-safe: callers must serialise
 * [transcribe] calls (the app does this with a single-thread dispatcher).
 */
class WhisperEngine private constructor(private var handle: Long) : Closeable {

    /** @param samples 16 kHz mono PCM in [-1, 1]. */
    fun transcribe(samples: FloatArray, vocabularyHint: String? = null, threads: Int = 0): String {
        check(handle != 0L) { "WhisperEngine is closed" }
        return WhisperNative.transcribe(handle, samples, vocabularyHint, threads)
            ?: throw TranscriptionException("Transcription failed or was cancelled")
    }

    fun cancel() {
        if (handle != 0L) WhisperNative.cancel(handle)
    }

    override fun close() {
        if (handle != 0L) {
            WhisperNative.free(handle)
            handle = 0L
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        fun load(model: File): WhisperEngine {
            require(model.isFile) { "Whisper model not found: ${model.path}" }
            val h = WhisperNative.init(model.absolutePath)
            if (h == 0L) throw TranscriptionException("Could not load Whisper model ${model.name}")
            return WhisperEngine(h)
        }
    }
}

class TranscriptionException(message: String) : RuntimeException(message)
