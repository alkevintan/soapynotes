package com.docnotes.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.docnotes.AppContainer
import com.docnotes.data.Note
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Field { Title, Subjective, Objective, Assessment, Plan, Transcript }

/**
 * Holds editable copies of a note's fields so typing never fights the database flow.
 * Edits autosave after a short pause; new SOAP output from the generator replaces the fields.
 */
class NoteViewModel(private val c: AppContainer, val id: Long) : ViewModel() {
    var note by mutableStateOf<Note?>(null)
        private set
    var deleted by mutableStateOf(false)
        private set
    private val values = mutableMapOf<Field, androidx.compose.runtime.MutableState<String>>()
    private var lastWrite = 0L
    private var saveJob: Job? = null

    init {
        viewModelScope.launch {
            c.db.notes().observe(id).collect { n ->
                if (n == null) { deleted = true; return@collect }
                if (note == null || n.updatedAt > lastWrite) load(n)
                note = n
            }
        }
    }

    private fun load(n: Note) {
        lastWrite = n.updatedAt
        Field.entries.forEach { f -> state(f).value = n.get(f) }
    }

    private fun state(f: Field) = values.getOrPut(f) { mutableStateOf("") }

    fun value(f: Field): String = state(f).value

    fun edit(f: Field, v: String) {
        state(f).value = v
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(600); save() }
    }

    suspend fun save() {
        val n = note ?: return
        val now = System.currentTimeMillis()
        lastWrite = now
        c.db.notes().update(
            n.copy(
                title = value(Field.Title),
                subjective = value(Field.Subjective),
                objective = value(Field.Objective),
                assessment = value(Field.Assessment),
                plan = value(Field.Plan),
                transcript = value(Field.Transcript),
                updatedAt = now,
            )
        )
    }

    fun regenerate() = viewModelScope.launch {
        saveJob?.cancel()
        save()
        c.generator.generate(id)
    }

    fun delete() = viewModelScope.launch {
        saveJob?.cancel()
        c.generator.cancel(id)
        c.db.notes().delete(id)
    }

    override fun onCleared() {
        // Flush a pending edit even though our scope is going away.
        if (saveJob?.isActive == true) c.scope.launch { save() }
    }

    private fun Note.get(f: Field) = when (f) {
        Field.Title -> title
        Field.Subjective -> subjective
        Field.Objective -> objective
        Field.Assessment -> assessment
        Field.Plan -> plan
        Field.Transcript -> transcript
    }
}
