package com.docnotes

import com.docnotes.dictation.TranscriptCleaner
import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptCleanerTest {
    @Test fun stripsMarkersAndJoins() {
        var t = TranscriptCleaner.append("", " [BLANK_AUDIO] Patient is a 54-year-old man ")
        t = TranscriptCleaner.append(t, "with chest pain. (silence)")
        assertEquals("Patient is a 54-year-old man with chest pain.", t)
    }

    @Test fun dropsSilenceHallucinations() {
        assertEquals("BP 120/80.", TranscriptCleaner.append("BP 120/80.", " Thank you."))
    }
}
