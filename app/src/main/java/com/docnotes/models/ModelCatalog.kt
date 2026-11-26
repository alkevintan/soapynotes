package com.docnotes.models

import kotlinx.serialization.Serializable

enum class ModelKind { SPEECH, WRITER }

@Serializable
data class ModelSpec(
    val id: String,
    val kind: ModelKind,
    val name: String,
    val description: String,
    val url: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val minRamGb: Int,
    /** Qwen3 models think by default; this suffix turns it off. */
    val promptSuffix: String = "",
    /** KV cache size for writer models: bounds dictation + note length, costs RAM. */
    val contextTokens: Int = 8192,
    /** Added by the user from a Hugging Face link. */
    val custom: Boolean = false,
)

object ModelCatalog {
    private const val HF = "https://huggingface.co"

    val all = listOf(
        ModelSpec(
            id = "whisper-base-en",
            kind = ModelKind.SPEECH,
            name = "Whisper base (English)",
            description = "Fast",
            url = "$HF/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
            fileName = "ggml-base.en.bin",
            sizeBytes = 147_964_211,
            sha256 = "a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002",
            minRamGb = 3,
        ),
        ModelSpec(
            id = "whisper-small-en",
            kind = ModelKind.SPEECH,
            name = "Whisper small (English)",
            description = "More accurate, ~3x slower",
            url = "$HF/ggerganov/whisper.cpp/resolve/main/ggml-small.en.bin",
            fileName = "ggml-small.en.bin",
            sizeBytes = 487_614_201,
            sha256 = "c6138d6d58ecc8322097e0f987c32f1be8bb0a18532a3f88f734d1bbf9c41e5d",
            minRamGb = 4,
        ),
        ModelSpec(
            id = "qwen2.5-1.5b-q4",
            kind = ModelKind.WRITER,
            name = "Qwen2.5 1.5B",
            description = "Fastest",
            url = "$HF/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1_117_320_736,
            sha256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
            minRamGb = 4,
        ),
        ModelSpec(
            id = "qwen3-1.7b-q8",
            kind = ModelKind.WRITER,
            name = "Qwen3 1.7B",
            description = "Recommended",
            url = "$HF/Qwen/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q8_0.gguf",
            fileName = "Qwen3-1.7B-Q8_0.gguf",
            sizeBytes = 1_834_426_016,
            sha256 = "061b54daade076b5d3362dac252678d17da8c68f07560be70818cace6590cb1a",
            minRamGb = 6,
            promptSuffix = "\n/no_think",
        ),
        ModelSpec(
            id = "qwen3-4b-q4",
            kind = ModelKind.WRITER,
            name = "Qwen3 4B",
            description = "Best quality, slowest",
            url = "$HF/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
            fileName = "Qwen3-4B-Q4_K_M.gguf",
            sizeBytes = 2_497_280_256,
            sha256 = "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
            minRamGb = 8,
            promptSuffix = "\n/no_think",
            contextTokens = 6144,
        ),
    )

    val defaultSpeech = all.first { it.id == "whisper-base-en" }
    val defaultWriter = all.first { it.id == "qwen3-1.7b-q8" }

    fun byId(id: String?): ModelSpec? = all.firstOrNull { it.id == id }
}
