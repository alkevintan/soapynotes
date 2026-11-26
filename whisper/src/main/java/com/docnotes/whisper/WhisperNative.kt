package com.docnotes.whisper

internal object WhisperNative {
    init {
        System.loadLibrary("whisper_jni")
    }

    external fun init(modelPath: String): Long
    external fun transcribe(handle: Long, samples: FloatArray, prompt: String?, threads: Int): String?
    external fun cancel(handle: Long)
    external fun free(handle: Long)
}
