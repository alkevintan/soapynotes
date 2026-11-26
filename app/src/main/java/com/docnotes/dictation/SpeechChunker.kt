package com.docnotes.dictation

import kotlin.math.sqrt

/**
 * Splits a live 16 kHz stream into chunks for Whisper (which works on <=30 s windows).
 * Once a chunk reaches [targetSec], it is cut at the next pause; if no pause arrives
 * by [maxSec], it is cut at the quietest point of the last [searchSec].
 */
class SpeechChunker(
    private val sampleRate: Int = 16_000,
    private val targetSec: Float = 18f,
    private val maxSec: Float = 28f,
    private val searchSec: Float = 6f,
    private val silenceRms: Float = 0.008f,
    private val windowMs: Int = 100,
) {
    private var buf = FloatArray(sampleRate * 32)
    private var len = 0
    private val win = sampleRate * windowMs / 1000

    val bufferedSeconds: Float get() = len.toFloat() / sampleRate

    /** @return chunks that became complete with this frame (usually none). */
    fun add(frame: FloatArray): List<FloatArray> {
        ensureCapacity(len + frame.size)
        frame.copyInto(buf, len)
        len += frame.size
        val out = mutableListOf<FloatArray>()
        while (true) out += nextCut() ?: break
        return out
    }

    /** Returns what is left (if it holds any speech) and resets. */
    fun flush(): FloatArray? {
        val rest = buf.copyOf(len)
        len = 0
        return rest.takeIf { hasSpeech(it) }
    }

    private fun nextCut(): FloatArray? {
        val target = (targetSec * sampleRate).toInt()
        val max = (maxSec * sampleRate).toInt()
        if (len < target) return null
        // Look for a pause after the target point.
        var i = target
        while (i + win <= len && i + win <= max) {
            if (rms(buf, i, win) < silenceRms) return cutAt(i + win / 2)
            i += win
        }
        if (len < max) return null
        // No pause: cut at the quietest window in the search region.
        val from = max - (searchSec * sampleRate).toInt()
        var best = from
        var bestRms = Float.MAX_VALUE
        var j = from
        while (j + win <= max) {
            val r = rms(buf, j, win)
            if (r < bestRms) { bestRms = r; best = j }
            j += win
        }
        return cutAt(best + win / 2)
    }

    private fun cutAt(at: Int): FloatArray? {
        val chunk = buf.copyOf(at)
        buf.copyInto(buf, 0, at, len)
        len -= at
        return chunk.takeIf { hasSpeech(it) } ?: FloatArray(0)
    }

    private fun ensureCapacity(n: Int) {
        if (n > buf.size) buf = buf.copyOf(maxOf(n, buf.size * 2))
    }

    /** True if at least ~300 ms of the audio is above the silence threshold. */
    fun hasSpeech(a: FloatArray): Boolean {
        var loud = 0
        var i = 0
        while (i + win <= a.size) {
            if (rms(a, i, win) >= silenceRms * 1.5f) loud++
            i += win
        }
        return loud * windowMs >= 300
    }

    companion object {
        fun rms(a: FloatArray, from: Int, n: Int): Float {
            var s = 0.0
            for (k in from until from + n) s += a[k] * a[k]
            return sqrt(s / n).toFloat()
        }
    }
}
