package com.docnotes

import com.docnotes.dictation.SpeechChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SpeechChunkerTest {
    private val sr = 16_000
    private fun tone(sec: Float) = FloatArray((sec * sr).toInt()) { (0.3 * sin(it * 0.05)).toFloat() }
    private fun silence(sec: Float) = FloatArray((sec * sr).toInt())

    private fun feed(c: SpeechChunker, audio: FloatArray): List<FloatArray> {
        val out = mutableListOf<FloatArray>()
        audio.toList().chunked(1600).forEach { out += c.add(it.toFloatArray()) }
        return out
    }

    @Test fun noCutBeforeTarget() {
        val c = SpeechChunker()
        assertTrue(feed(c, tone(15f)).isEmpty())
    }

    @Test fun cutsAtFirstPauseAfterTarget() {
        val c = SpeechChunker()
        val chunks = feed(c, tone(20f) + silence(0.5f) + tone(3f))
        assertEquals(1, chunks.size)
        // Cut lands inside the pause, ~20 s in.
        assertTrue(chunks[0].size / sr.toFloat() in 20f..20.5f)
    }

    @Test fun forcesCutAtMaxWithoutPause() {
        val c = SpeechChunker()
        val chunks = feed(c, tone(35f))
        assertEquals(1, chunks.size)
        assertTrue(chunks[0].size <= 28 * sr)
    }

    @Test fun silentChunksAreDropped() {
        val c = SpeechChunker()
        val chunks = feed(c, silence(30f)).filter { it.isNotEmpty() }
        assertTrue(chunks.isEmpty())
        assertNull(c.flush())
    }

    @Test fun flushReturnsTailWithSpeech() {
        val c = SpeechChunker()
        feed(c, tone(4f))
        assertEquals(4 * sr, c.flush()!!.size)
        assertNull(c.flush())
    }

    @Test fun noAudioIsLost() {
        val c = SpeechChunker()
        val audio = tone(19f) + silence(0.3f) + tone(25f) + silence(0.2f) + tone(10f)
        val chunks = feed(c, audio)
        val total = chunks.sumOf { it.size } + (c.flush()?.size ?: 0)
        assertEquals(audio.size, total)
    }
}
