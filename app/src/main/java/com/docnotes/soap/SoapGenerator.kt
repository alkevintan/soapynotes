package com.docnotes.soap

import com.docnotes.data.NoteDao
import com.docnotes.models.ModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GenerationProgress(
    val section: String? = null,
    val tokens: Int = 0,
    val loading: Boolean = true,
    val startedAt: Long = System.currentTimeMillis(),
    /** Sections parsed from the output so far; the one being written may be mid-sentence. */
    val partial: SoapNote = SoapNote(),
    /** Keys whose value is complete (a later key has started). */
    val done: Set<String> = emptySet(),
)

/** Writes SOAP sections into notes. One generation at a time; others queue. */
class SoapGenerator(
    private val dao: NoteDao,
    private val models: ModelManager,
    private val engines: com.docnotes.Engines,
    private val scope: CoroutineScope,
) {

    private val _running = MutableStateFlow<Map<Long, GenerationProgress>>(emptyMap())
    val running: StateFlow<Map<Long, GenerationProgress>> = _running.asStateFlow()

    private val _errors = MutableStateFlow<Map<Long, String>>(emptyMap())
    val errors: StateFlow<Map<Long, String>> = _errors.asStateFlow()

    private val jobs = mutableMapOf<Long, Job>()
    @Volatile private var activeNote: Long? = null

    fun generate(noteId: Long) {
        if (jobs[noteId]?.isActive == true) return
        _errors.update { it - noteId }
        _running.update { it + (noteId to GenerationProgress()) }
        jobs[noteId] = scope.launch {
            try {
                val note = dao.get(noteId) ?: return@launch
                if (note.transcript.isBlank()) throw IllegalStateException("Nothing was transcribed")
                val spec = models.writer.value
                val t0 = System.currentTimeMillis()
                val result = engines.withLlama { engine ->
                    activeNote = noteId
                    run {
                        var tokens = 0
                        val raw = engine.generate(
                            system = SoapPrompt.system,
                            user = SoapPrompt.user(note.transcript, spec.promptSuffix),
                            grammar = SoapPrompt.grammar,
                            maxTokens = 2048,
                        ) { soFar ->
                            tokens++
                            val keys = SoapParser.partialFields(soFar)
                            val partial = SoapParser.parse(soFar)
                            _running.update { m ->
                                val prev = m[noteId] ?: GenerationProgress()
                                m + (noteId to prev.copy(
                                    section = keys.lastOrNull(), tokens = tokens, loading = false,
                                    partial = partial, done = keys.dropLast(1).toSet(),
                                ))
                            }
                        }
                        SoapParser.parse(raw)
                    }
                }
                val latest = dao.get(noteId) ?: return@launch
                dao.update(
                    latest.copy(
                        title = latest.title.ifBlank { result.title },
                        subjective = result.subjective,
                        objective = result.objective,
                        assessment = result.assessment,
                        plan = result.plan,
                        generatedBy = spec.name,
                        generationMs = System.currentTimeMillis() - t0,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.message != "cancelled") _errors.update { it + (noteId to (e.message ?: "Generation failed")) }
            } finally {
                activeNote = null
                _running.update { it - noteId }
                jobs.remove(noteId)
            }
        }
    }

    fun cancel(noteId: Long) {
        if (activeNote == noteId) engines.cancelLlama()
        jobs[noteId]?.cancel()
    }
}
