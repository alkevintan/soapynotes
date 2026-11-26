package com.docnotes.dictation

/** Removes Whisper artefacts and joins chunk transcripts. */
object TranscriptCleaner {
    private val markers = Regex("""\[(BLANK_AUDIO|MUSIC|NOISE|SILENCE|INAUDIBLE)[^\]]*]|\((silence|music|noise|inaudible)[^)]*\)""", RegexOption.IGNORE_CASE)

    // Whisper's well-known hallucinations on silence or noise.
    private val hallucinations = setOf(
        "thank you.", "thanks for watching!", "thank you for watching.", "you", ".", "bye.",
    )

    fun clean(chunk: String): String {
        val t = markers.replace(chunk, " ").replace(Regex("\\s+"), " ").trim()
        return if (t.lowercase() in hallucinations) "" else t
    }

    fun append(existing: String, chunk: String): String {
        val c = clean(chunk)
        if (c.isEmpty()) return existing
        if (existing.isBlank()) return c
        return existing.trimEnd() + " " + c
    }
}
