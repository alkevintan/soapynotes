package com.docnotes.models

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val bytes: Long, val total: Long) : ModelState {
        val fraction: Float get() = if (total > 0) bytes.toFloat() / total else 0f
    }
    data object Verifying : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

class ModelManager(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("models", Context.MODE_PRIVATE)
    private val http = OkHttpClient()
    private val jobs = mutableMapOf<String, Job>()

    /** Private, excluded from backup. */
    val dir: File = File(context.noBackupFilesDir, "models").apply { mkdirs() }

    /** Drop-in folder for sideloading: adb push <file> /sdcard/Android/data/com.docnotes/files/models/ */
    val sideloadDir: File? = context.getExternalFilesDir("models")

    private val json = Json { ignoreUnknownKeys = true }
    private val _custom = MutableStateFlow(
        runCatching { json.decodeFromString<List<ModelSpec>>(prefs.getString("custom", null) ?: "[]") }
            .getOrDefault(emptyList())
    )
    private val _all = MutableStateFlow(ModelCatalog.all + _custom.value)
    /** Built-in catalog followed by the user's own models. */
    val all: StateFlow<List<ModelSpec>> = _all.asStateFlow()
    private fun byId(id: String?) = _all.value.firstOrNull { it.id == id }

    private val _states = MutableStateFlow(_all.value.associate { it.id to initialState(it) })
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    private val _speech = MutableStateFlow(byId(prefs.getString("speech", null)) ?: ModelCatalog.defaultSpeech)
    val speech: StateFlow<ModelSpec> = _speech.asStateFlow()

    private val _writer = MutableStateFlow(byId(prefs.getString("writer", null)) ?: ModelCatalog.defaultWriter)
    val writer: StateFlow<ModelSpec> = _writer.asStateFlow()

    val deviceRamGb: Int by lazy {
        val mi = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        // totalMem excludes kernel-reserved memory; round up so an "8 GB" phone reads as 8.
        Math.ceil(mi.totalMem / 1_073_741_824.0).toInt()
    }

    fun file(spec: ModelSpec) = File(dir, spec.fileName)

    fun isReady(spec: ModelSpec) = states.value[spec.id] == ModelState.Ready

    fun select(spec: ModelSpec) {
        when (spec.kind) {
            ModelKind.SPEECH -> { _speech.value = spec; prefs.edit().putString("speech", spec.id).apply() }
            ModelKind.WRITER -> { _writer.value = spec; prefs.edit().putString("writer", spec.id).apply() }
        }
    }

    private fun initialState(spec: ModelSpec): ModelState =
        if (file(spec).length() == spec.sizeBytes) ModelState.Ready else ModelState.Missing

    private fun set(spec: ModelSpec, state: ModelState) = _states.update { it + (spec.id to state) }

    /** Moves any catalog model found in [sideloadDir] into private storage, after verifying it. */
    fun importSideloaded() {
        val src = sideloadDir ?: return
        for (spec in _all.value) {
            val f = File(src, spec.fileName)
            if (!f.isFile || isReady(spec) || jobs[spec.id]?.isActive == true) continue
            jobs[spec.id] = scope.launch(Dispatchers.IO) {
                runCatching {
                    val part = File(dir, spec.fileName + ".part")
                    f.inputStream().use { input ->
                        FileOutputStream(part).use { out -> copy(spec, input, out, 0, f.length()) }
                    }
                    finish(spec, part)
                    f.delete()
                }.onFailure { set(spec, ModelState.Failed(it.message ?: "Import failed")) }
            }
        }
    }

    fun download(spec: ModelSpec) {
        if (jobs[spec.id]?.isActive == true) return
        jobs[spec.id] = scope.launch(Dispatchers.IO) {
            try {
                val part = File(dir, spec.fileName + ".part")
                var have = if (part.exists()) part.length() else 0L
                if (have > spec.sizeBytes) { part.delete(); have = 0 }
                set(spec, ModelState.Downloading(have, spec.sizeBytes))
                if (have < spec.sizeBytes) {
                    val req = Request.Builder().url(spec.url).apply {
                        if (have > 0) header("Range", "bytes=$have-")
                    }.build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("Server returned ${resp.code}")
                        // Server ignored the Range header: start over.
                        if (have > 0 && resp.code != 206) have = 0
                        val body = resp.body
                        FileOutputStream(part, have > 0).use { out ->
                            copy(spec, body.byteStream(), out, have, spec.sizeBytes)
                        }
                    }
                }
                finish(spec, part)
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                set(spec, ModelState.Failed(e.message ?: "Download failed"))
            }
        }
    }

    private suspend fun copy(spec: ModelSpec, input: java.io.InputStream, out: FileOutputStream, start: Long, total: Long) {
        val buf = ByteArray(1 shl 16)
        var done = start
        var lastReport = 0L
        while (true) {
            coroutineContext.ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            if (done - lastReport > 4_000_000) {
                lastReport = done
                set(spec, ModelState.Downloading(done, total))
            }
        }
    }

    private fun finish(spec: ModelSpec, part: File) {
        set(spec, ModelState.Verifying)
        if (part.length() != spec.sizeBytes) {
            part.delete()
            throw IOException("Incomplete file (${part.length()} of ${spec.sizeBytes} bytes)")
        }
        if (sha256(part) != spec.sha256) {
            part.delete()
            throw IOException("Checksum mismatch: file is corrupt")
        }
        if (!part.renameTo(file(spec))) throw IOException("Could not save model")
        set(spec, ModelState.Ready)
    }

    fun cancel(spec: ModelSpec) {
        jobs.remove(spec.id)?.cancel()
        set(spec, ModelState.Missing)
    }

    fun delete(spec: ModelSpec) {
        cancel(spec)
        file(spec).delete()
        File(dir, spec.fileName + ".part").delete()
        set(spec, ModelState.Missing)
    }

    /**
     * Adds a model from a pasted Hugging Face file link and starts downloading it. Size and SHA-256
     * come from Hugging Face's LFS metadata (redirect headers), so the file is verified like the
     * built-in ones.
     */
    suspend fun addFromHuggingFace(link: String): ModelSpec = withContext(Dispatchers.IO) {
        val f = HfFile.parse(link)
            ?: throw IOException("Paste a link to a single file, e.g. huggingface.co/…/blob/main/model.gguf")
        val kind = f.kind ?: throw IOException("Only .gguf (note) or .bin (speech) files are supported")
        val req = Request.Builder().url(f.resolveUrl).head().build()
        val (size, sha) = http.newBuilder().followRedirects(false).build().newCall(req).execute().use { r ->
            when (r.code) {
                401, 403 -> throw IOException("This model needs a Hugging Face login (gated)")
                404 -> throw IOException("File not found")
            }
            val size = r.header("X-Linked-Size")?.toLongOrNull()
            val sha = r.header("X-Linked-ETag")?.trim('"', ' ', 'W', '/')?.lowercase()
            if (size == null || sha == null || !sha.matches(Regex("[0-9a-f]{64}")))
                throw IOException("Couldn't read the file's size and checksum (HTTP ${r.code})")
            size to sha
        }
        val id = "hf:${f.repo}/${f.path}"
        byId(id)?.let { return@withContext it }
        val gb = size / 1_073_741_824.0
        val spec = ModelSpec(
            id = id,
            kind = kind,
            name = f.fileName.substringBeforeLast('.'),
            description = f.repo,
            url = f.resolveUrl,
            // Prefix with a hash of the id so two repos' "model.gguf" can't collide.
            fileName = "custom-" + Integer.toHexString(id.hashCode()) + "-" + f.fileName,
            sizeBytes = size,
            sha256 = sha,
            // Weights plus KV cache and the app: a rough rule of thumb.
            minRamGb = Math.ceil(gb * 1.5 + 2).toInt(),
            promptSuffix = if (f.fileName.contains("qwen3", ignoreCase = true)) "\n/no_think" else "",
            contextTokens = if (gb > 2) 6144 else 8192,
            custom = true,
        )
        _custom.update { it + spec }
        saveCustom()
        _all.value = ModelCatalog.all + _custom.value
        set(spec, ModelState.Missing)
        download(spec)
        spec
    }

    /** Deletes a user-added model's file and forgets it. Falls back to the default if it was selected. */
    fun remove(spec: ModelSpec) {
        if (!spec.custom) return
        delete(spec)
        _custom.update { list -> list.filterNot { it.id == spec.id } }
        saveCustom()
        _all.value = ModelCatalog.all + _custom.value
        _states.update { it - spec.id }
        if (_speech.value.id == spec.id) select(ModelCatalog.defaultSpeech)
        if (_writer.value.id == spec.id) select(ModelCatalog.defaultWriter)
    }

    private fun saveCustom() = prefs.edit().putString("custom", json.encodeToString(_custom.value)).apply()

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
