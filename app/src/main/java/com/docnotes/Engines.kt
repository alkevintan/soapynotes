package com.docnotes

import android.util.Log
import com.docnotes.llama.LlamaEngine
import com.docnotes.models.ModelManager
import com.docnotes.models.ModelSpec
import com.docnotes.soap.SoapPrompt
import com.docnotes.whisper.WhisperEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

sealed interface WarmState {
    data object Idle : WarmState
    data class Loading(val what: String) : WarmState
    data object Ready : WarmState
}

/**
 * Keeps the speech and writer models resident for the life of the process, so a new
 * dictation never waits for a model load. Each engine has its own thread; all calls
 * into an engine go through that thread.
 */
class Engines(
    private val models: ModelManager,
    private val scope: CoroutineScope,
    private val keepAlive: com.docnotes.soap.WritingService.KeepAlive,
) {
    val whisperThread = Executors.newSingleThreadExecutor { Thread(it, "whisper") }.asCoroutineDispatcher()
    val llmThread = Executors.newSingleThreadExecutor { Thread(it, "llm") }.asCoroutineDispatcher()

    private val _warm = MutableStateFlow<WarmState>(WarmState.Idle)
    /** Loading while the splash should stay up. */
    val warm: StateFlow<WarmState> = _warm.asStateFlow()

    private val _preparing = MutableStateFlow(false)
    /** True while the system prompt is being cached in the background after the splash. */
    val preparing: StateFlow<Boolean> = _preparing.asStateFlow()

    private var whisper: WhisperEngine? = null
    private var whisperSpec: String? = null
    private var llama: LlamaEngine? = null
    private var llamaSpec: String? = null
    @Volatile private var llamaForCancel: LlamaEngine? = null

    /** Loads both models (splash), then evaluates the fixed system prompt in the background. */
    fun warmUp() {
        if (_warm.value != WarmState.Idle) return
        scope.launch {
            val t0 = System.currentTimeMillis()
            if (models.isReady(models.speech.value)) {
                _warm.value = WarmState.Loading("speech model")
                runCatching { whisper() }.onFailure { Log.w(TAG, "whisper warm-up failed", it) }
            }
            if (models.isReady(models.writer.value)) {
                _warm.value = WarmState.Loading("note model")
                runCatching { withLlama { } }.onFailure { Log.w(TAG, "llm warm-up failed", it) }
            }
            Log.i(TAG, "models loaded in ${System.currentTimeMillis() - t0} ms")
            _warm.value = WarmState.Ready
            // Not part of the splash: this takes tens of seconds on low-end phones. It runs on
            // the llm thread, so a note requested meanwhile simply queues behind it.
            if (models.isReady(models.writer.value)) {
                _preparing.value = true
                runCatching {
                    withLlama { val t = System.currentTimeMillis(); it.prepare(SoapPrompt.system)
                        Log.i(TAG, "system prompt cached in ${System.currentTimeMillis() - t} ms") }
                }.onFailure { Log.w(TAG, "prompt warm-up failed", it) }
                _preparing.value = false
            }
        }
    }

    /** The current speech model, loaded on first use. */
    suspend fun whisper(): WhisperEngine = withContext(whisperThread) {
        val spec = models.speech.value
        whisper?.takeIf { whisperSpec == spec.id } ?: run {
            whisper?.close()
            whisper = null
            WhisperEngine.load(models.file(spec)).also { whisper = it; whisperSpec = spec.id }
        }
    }

    fun cancelWhisper() = whisper?.cancel()

    /** Runs [block] on the llm thread with the current writer model, loaded on first use. */
    suspend fun <T> withLlama(block: (LlamaEngine) -> T): T {
        keepAlive.acquire()
        try {
            return withContext(llmThread) {
                val engine = llamaFor(models.writer.value)
                llamaForCancel = engine
                try { block(engine) } finally { llamaForCancel = null }
            }
        } finally {
            keepAlive.release()
        }
    }

    fun cancelLlama() = llamaForCancel?.cancel()

    private fun llamaFor(spec: ModelSpec): LlamaEngine =
        llama?.takeIf { llamaSpec == spec.id } ?: run {
            llama?.close()
            llama = null
            LlamaEngine.load(models.file(spec), spec.contextTokens).also { llama = it; llamaSpec = spec.id }
        }

    private companion object { const val TAG = "Engines" }
}
