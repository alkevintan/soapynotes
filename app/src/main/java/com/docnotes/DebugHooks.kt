package com.docnotes

import android.content.Intent
import android.util.Log
import com.docnotes.data.Note
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug builds only. End-to-end test without a microphone:
 *   adb push sample.wav /sdcard/Android/data/com.docnotes/files/
 *   adb shell am start --activity-single-top -n com.docnotes/.ui.MainActivity --es debug_wav sample.wav
 * (--activity-single-top: without it Android drops the extras if the app is already open)
 * Expects 16 kHz mono 16-bit PCM WAV. Logs results under tag "DocNotesE2E".
 */
object DebugHooks {
    private const val TAG = "DocNotesE2E"

    fun handle(c: AppContainer, intent: Intent?, onNote: (Long) -> Unit) {
        if (!BuildConfig.DEBUG) return
        intent?.getIntExtra("debug_seed", 0)?.takeIf { it > 0 }?.let { n ->
            intent.removeExtra("debug_seed")
            c.scope.launch { seed(c, n) }
        }
        if (intent?.getBooleanExtra("debug_latest", false) == true) {
            intent.removeExtra("debug_latest")
            c.scope.launch {
                val dao = c.db.notes()
                for (latest in dao.observeSummaries().first().take(3)) {
                    val n = dao.get(latest.id) ?: continue
                    Log.i(TAG, "latest #${n.id} by ${n.generatedBy}: ${n.title}")
                    Log.i(TAG, "T: ${n.transcript}")
                    for ((k, v) in listOf("S" to n.subjective, "O" to n.objective, "A" to n.assessment, "P" to n.plan)) {
                        val flags = com.docnotes.soap.Grounding.ungrounded(v, n.transcript).map { v.substring(it.first, it.last + 1) }
                        Log.i(TAG, "$k: ${v.replace("\n", " | ")}   FLAGGED=$flags")
                    }
                }
            }
        }
        intent?.getStringExtra("debug_find")?.let { q ->
            intent.removeExtra("debug_find")
            c.scope.launch {
                val dao = c.db.notes()
                val hits = dao.search(com.docnotes.data.likePattern(q)).first()
                Log.i(TAG, "find '$q': ${hits.size} hits ${hits.take(5).map { it.id to it.title }}")
                hits.firstOrNull()?.let { h -> Log.i(TAG, "  row ${h.id}: ${dao.get(h.id)?.let { it.copy(transcript = it.transcript.take(40)) }}") }
            }
        }
        val name = intent?.getStringExtra("debug_wav") ?: return
        intent.removeExtra("debug_wav")
        val dir = c.models.sideloadDir?.parentFile ?: return
        c.scope.launch {
            val t0 = System.currentTimeMillis()
            val samples = readWav(File(dir, name))
            Log.i(TAG, "audio ${samples.size / 16000f}s")
            c.dictation.simulate(samples)
            val done = c.dictation.finish()
            val t1 = System.currentTimeMillis()
            Log.i(TAG, "transcript (${t1 - t0} ms): ${done.transcript}")
            val id = c.db.notes().insert(Note(transcript = done.transcript, dictationMs = done.elapsedMs))
            c.dictation.reset()
            onNote(id)
            c.generator.generate(id)
            c.generator.running.first { id !in it }
            val n = c.db.notes().get(id)
            Log.i(TAG, "soap (${System.currentTimeMillis() - t1} ms) error=${c.generator.errors.value[id]}")
            Log.i(TAG, "title: ${n?.title}")
            Log.i(TAG, "S: ${n?.subjective}")
            Log.i(TAG, "O: ${n?.objective}")
            Log.i(TAG, "A: ${n?.assessment}")
            Log.i(TAG, "P: ${n?.plan}")
        }
    }

    /** Inserts [n] obviously fake notes spread over the last three years. */
    private suspend fun seed(c: AppContainer, n: Int) {
        val now = System.currentTimeMillis()
        val span = 3L * 365 * 24 * 3600 * 1000
        val rnd = java.util.Random(42)
        repeat(n) { i ->
            val t = now - (rnd.nextDouble() * span).toLong()
            c.db.notes().insert(
                Note(createdAt = t, updatedAt = t, title = "Sample note ${i + 1}",
                    transcript = "Sample dictation for scroll testing.", assessment = "- Sample")
            )
        }
        Log.i(TAG, "seeded $n sample notes")
    }

    private fun readWav(f: File): FloatArray {
        val bytes = f.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        // Walk RIFF chunks to "data".
        var p = 12
        while (p + 8 <= bytes.size) {
            val id = String(bytes, p, 4)
            val len = bb.getInt(p + 4)
            if (id == "data") {
                val n = len / 2
                return FloatArray(n) { bb.getShort(p + 8 + it * 2) / 32768f }
            }
            p += 8 + len
        }
        error("no data chunk in ${f.name}")
    }
}
