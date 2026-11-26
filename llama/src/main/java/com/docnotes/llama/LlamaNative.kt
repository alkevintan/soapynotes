package com.docnotes.llama

internal fun interface PieceCallback {
    /** @return false to stop generation. */
    fun onPiece(bytes: ByteArray): Boolean
}

internal object LlamaNative {
    init {
        System.loadLibrary("llama_jni")
    }

    external fun load(modelPath: String, nCtx: Int, threads: Int): Long
    external fun prepare(handle: Long, system: String, threads: Int): Boolean
    external fun generate(
        handle: Long,
        system: String,
        user: String,
        grammar: String?,
        maxTokens: Int,
        callback: PieceCallback,
    ): ByteArray?
    external fun cancel(handle: Long)
    external fun free(handle: Long)
}
