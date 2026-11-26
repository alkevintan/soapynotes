package com.docnotes.models

import java.net.URI
import java.net.URLDecoder

/** A single file in a Hugging Face repo, parsed from a link someone pasted. */
data class HfFile(val repo: String, val revision: String, val path: String) {
    val fileName: String get() = path.substringAfterLast('/')
    val resolveUrl: String get() = "https://huggingface.co/$repo/resolve/$revision/$path"

    /** .gguf → note model (llama.cpp); .bin → speech model (whisper.cpp ggml). */
    val kind: ModelKind?
        get() = when {
            fileName.endsWith(".gguf", ignoreCase = true) -> ModelKind.WRITER
            fileName.endsWith(".bin", ignoreCase = true) -> ModelKind.SPEECH
            else -> null
        }

    companion object {
        /**
         * Accepts huggingface.co or hf.co links of the form `/{owner}/{repo}/blob|resolve/{rev}/{path}`,
         * with or without a query string. Returns null for anything else (e.g. a repo page).
         */
        fun parse(link: String): HfFile? {
            val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
            if (uri.scheme !in setOf("https", "http")) return null
            if (uri.host?.lowercase() !in setOf("huggingface.co", "www.huggingface.co", "hf.co")) return null
            val parts = (uri.rawPath ?: return null).trim('/').split('/')
                .map { URLDecoder.decode(it, "UTF-8") }
            if (parts.size < 5 || parts[2] !in setOf("blob", "resolve")) return null
            val path = parts.drop(4).joinToString("/")
            if (path.isBlank() || parts.any { it == ".." || it.isEmpty() }) return null
            return HfFile("${parts[0]}/${parts[1]}", parts[3], path)
        }
    }
}
