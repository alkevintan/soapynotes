package com.docnotes.dictation

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.docnotes.models.ModelManager
import com.docnotes.whisper.WhisperEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DictationState(
    val phase: Phase = Phase.Idle,
    val transcript: String = "",
    val elapsedMs: Long = 0,
    val level: Float = 0f,
    /** Chunks recorded but not yet transcribed. */
    val pending: Int = 0,
    val error: String? = null,
    /** When the user pressed stop; drives the "finishing" timer. */
    val finishingSince: Long = 0,
) {
    enum class Phase { Idle, Loading, Recording, Paused, Finishing, Done }
}

/**
 * Owns one dictation at a time: capture → chunk → transcribe, all on-device.
 * Audio lives only in memory and is discarded once transcribed.
 */
class DictationController(
    private val context: Context,
    private val models: ModelManager,
    private val engines: com.docnotes.Engines,
    private val scope: CoroutineScope,
) {
    private val whisperThread get() = engines.whisperThread

    private val _state = MutableStateFlow(DictationState())
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private var engine: WhisperEngine? = null
    private var recorder: AudioRecorder? = null
    private var chunker = SpeechChunker()
    private var chunks = Channel<FloatArray>(Channel.UNLIMITED)
    private var worker: Job? = null
    private var recordedSamples = 0L

    val isActive: Boolean
        get() = state.value.phase in setOf(DictationState.Phase.Loading, DictationState.Phase.Recording,
            DictationState.Phase.Paused, DictationState.Phase.Finishing)

    fun start(useMicrophone: Boolean = true) {
        if (isActive) return
        _state.value = DictationState(phase = DictationState.Phase.Loading)
        chunker = SpeechChunker()
        chunks = Channel(Channel.UNLIMITED)
        recordedSamples = 0
        if (useMicrophone) {
            // A microphone foreground service without RECORD_AUDIO kills the process, so check first.
            val granted = ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                _state.value = DictationState(error = "Microphone permission is needed to dictate.")
                return
            }
            ContextCompat.startForegroundService(context, Intent(context, DictationService::class.java))
        }

        scope.launch {
            try {
                engine = engines.whisper() // already resident after the launch warm-up
            } catch (e: Exception) {
                fail("Could not load speech model: ${e.message}")
                return@launch
            }
            worker = launch(whisperThread) {
                for (chunk in chunks) {
                    val text = runCatching { engine!!.transcribe(chunk, VOCAB_HINT) }.getOrElse { "" }
                    _state.update { it.copy(transcript = TranscriptCleaner.append(it.transcript, text), pending = it.pending - 1) }
                }
            }
            try {
                if (useMicrophone) recorder = AudioRecorder(::onFrame).also { it.start() }
                _state.update { it.copy(phase = DictationState.Phase.Recording) }
            } catch (e: Exception) {
                fail("Could not start the microphone: ${e.message}")
            }
        }
    }

    private fun onFrame(frame: FloatArray) {
        recordedSamples += frame.size
        val level = (SpeechChunker.rms(frame, 0, frame.size) * 8f).coerceIn(0f, 1f)
        val ready = chunker.add(frame).filter { it.isNotEmpty() }
        ready.forEach { chunks.trySend(it) }
        _state.update {
            it.copy(
                elapsedMs = recordedSamples * 1000 / WhisperEngine.SAMPLE_RATE,
                level = level,
                pending = it.pending + ready.size,
            )
        }
    }

    /**
     * Debug builds only: runs pre-recorded 16 kHz mono audio through the same chunk →
     * transcribe path as the microphone, in real time ×[speed].
     */
    suspend fun simulate(samples: FloatArray, speed: Int = 20) {
        start(useMicrophone = false)
        while (state.value.phase == DictationState.Phase.Loading) kotlinx.coroutines.delay(50)
        val frame = WhisperEngine.SAMPLE_RATE / 10
        var i = 0
        while (i < samples.size && state.value.phase == DictationState.Phase.Recording) {
            onFrame(samples.copyOfRange(i, minOf(samples.size, i + frame)))
            i += frame
            kotlinx.coroutines.delay(100L / speed)
        }
    }

    fun pause() {
        recorder?.paused = true
        _state.update { it.copy(phase = DictationState.Phase.Paused, level = 0f) }
    }

    fun resume() {
        recorder?.paused = false
        _state.update { it.copy(phase = DictationState.Phase.Recording) }
    }

    /** Stops recording and waits for the remaining audio to be transcribed. */
    suspend fun finish(): DictationState {
        recorder?.stop()
        recorder = null
        _state.update { it.copy(phase = DictationState.Phase.Finishing, level = 0f, finishingSince = System.currentTimeMillis()) }
        chunker.flush()?.let { tail ->
            _state.update { it.copy(pending = it.pending + 1) }
            chunks.trySend(padToMinimum(tail))
        }
        chunks.close()
        worker?.join()
        release()
        _state.update { it.copy(phase = DictationState.Phase.Done, pending = 0) }
        return state.value
    }

    fun discard() {
        recorder?.stop()
        recorder = null
        engines.cancelWhisper()
        chunks.close()
        worker?.cancel()
        scope.launch { worker?.join(); release() }
        _state.value = DictationState()
    }

    /** Call after the finished transcript has been saved. */
    fun reset() {
        if (!isActive) _state.value = DictationState()
    }

    private suspend fun release() {
        // The engine stays loaded for the next dictation; only drop our reference.
        engine = null
        context.stopService(Intent(context, DictationService::class.java))
    }

    private suspend fun fail(message: String) {
        recorder?.stop()
        recorder = null
        chunks.close()
        worker?.cancel()
        release()
        _state.value = DictationState(error = message)
    }

    private fun padToMinimum(a: FloatArray): FloatArray {
        val min = WhisperEngine.SAMPLE_RATE * 1 + WhisperEngine.SAMPLE_RATE / 5
        return if (a.size >= min) a else a.copyOf(min)
    }

    companion object {
        /** Primes Whisper's decoder towards clinical vocabulary and punctuation. */
        const val VOCAB_HINT =
            "Clinical dictation. Patient presents with chest pain, shortness of breath. BP 132/84, HR 88, SpO2 97%. " +
                "History of hypertension, type 2 diabetes mellitus, on metformin 500 mg BD and amlodipine 5 mg OD. " +
                "Plan: ECG, FBC, U&E, HbA1c; review in two weeks."
    }
}
