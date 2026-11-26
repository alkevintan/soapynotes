package com.docnotes.llama

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File

/**
 * llama.cpp model with one long-lived context. Consecutive prompts that share a prefix
 * (e.g. the same system prompt) reuse its KV cache. Not thread-safe: serialise calls.
 */
class LlamaEngine private constructor(private var handle: Long) : Closeable {

    /**
     * Pre-evaluates the system prompt so the next [generate] with it skips that work.
     * @param threads if > 0, temporarily use this many threads (background work).
     */
    fun prepare(system: String, threads: Int = 0): Boolean {
        check(handle != 0L) { "LlamaEngine is closed" }
        return LlamaNative.prepare(handle, system, threads)
    }

    /**
     * @param onText receives the full text generated so far after every token.
     * @return the complete generated text.
     */
    fun generate(
        system: String,
        user: String,
        grammar: String? = null,
        maxTokens: Int = 1024,
        onText: (String) -> Unit = {},
    ): String {
        check(handle != 0L) { "LlamaEngine is closed" }
        val buf = ByteArrayOutputStream()
        val bytes = LlamaNative.generate(handle, system, user, grammar, maxTokens) { piece ->
            buf.write(piece)
            // Partial UTF-8 sequences decode to U+FFFD until the next piece completes them.
            onText(buf.toString(Charsets.UTF_8))
            true
        } ?: throw GenerationException("Generation failed")
        return bytes.toString(Charsets.UTF_8)
    }

    fun cancel() {
        if (handle != 0L) LlamaNative.cancel(handle)
    }

    override fun close() {
        if (handle != 0L) {
            LlamaNative.free(handle)
            handle = 0L
        }
    }

    companion object {
        /** @param contextTokens KV cache size; bounds prompt + output length. */
        fun load(model: File, contextTokens: Int = 8192, threads: Int = 0): LlamaEngine {
            require(model.isFile) { "LLM model not found: ${model.path}" }
            val h = LlamaNative.load(model.absolutePath, contextTokens, threads)
            if (h == 0L) throw GenerationException("Could not load model ${model.name}")
            return LlamaEngine(h)
        }
    }
}

class GenerationException(message: String) : RuntimeException(message)
