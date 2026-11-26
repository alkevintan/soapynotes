package com.docnotes.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val title: String = "",
    val transcript: String = "",
    val subjective: String = "",
    val objective: String = "",
    val assessment: String = "",
    val plan: String = "",
    val dictationMs: Long = 0,
    /** Name of the model that wrote the SOAP sections, empty if none yet. */
    val generatedBy: String = "",
    /** Wall time the model took to write the SOAP sections (load + read + write). */
    val generationMs: Long = 0,
    /** Hidden from the main list; still searchable. */
    val archived: Boolean = false,
) {
    val hasSoap: Boolean get() = listOf(subjective, objective, assessment, plan).any { it.isNotBlank() }
}

/** What the notes list needs per row — a few hundred bytes instead of the whole note. */
data class NoteSummary(
    val id: Long,
    val createdAt: Long,
    val title: String,
    /** First ~160 chars of the assessment, or of the transcript if there is no note yet. */
    val preview: String,
    val hasSoap: Boolean,
    val archived: Boolean = false,
)
