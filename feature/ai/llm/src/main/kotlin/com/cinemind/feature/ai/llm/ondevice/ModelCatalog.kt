package com.cinemind.feature.ai.llm.ondevice

/** A downloadable on-device model. Files come straight from the publisher's Hugging Face repo. */
data class ModelSpec(
    val id: String,
    val name: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    /** SHA-256 of the file as published (Hugging Face LFS oid); checked after download. */
    val sha256: String,
    val license: String,
    val summary: String,
    val supportsImages: Boolean,
    /** Accepts speech audio (Gemma 4 E2B/E4B have an audio encoder). Used for speech-to-text. */
    val supportsAudio: Boolean = false,
    /**
     * Runtime file format. Bump only when a runtime upgrade can no longer read files verified by an
     * older app; installed models of another format are kept until a replacement is verified.
     */
    val format: String = "litertlm-1",
    /**
     * A text-only reasoning model (thinks before answering) used for planning and decisions; it
     * never replaces the picture / speech model, it is chosen separately.
     */
    val reasoning: Boolean = false,
    /** Typical decode speed on a flagship phone GPU (from the publisher's measurements). */
    val tokensPerSecond: Float = 25f,
    /** A speech-to-text model (Whisper) run with LiteRT, not a language model. */
    val speech: Boolean = false,
    /** A small vision tool (face finder, upscaler, depth) used by editor features, not a language model. */
    val tool: Boolean = false,
)

/**
 * Models offered in the app. Chosen because they run on Google's LiteRT-LM runtime with GPU
 * acceleration, accept images, are Apache-2.0 and need no account to download.
 * The master spec's preferred Qwen2.5-VL-7B has no LiteRT-LM build and is too heavy for a phone at
 * present; the benchmark screen exists so the choice is made from real numbers on the device.
 */
object ModelCatalog {

    val GEMMA_4_E2B = ModelSpec(
        id = "gemma-4-e2b",
        name = "Gemma 4 E2B (recommended)",
        fileName = "gemma-4-E2B-it.litertlm",
        url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        sizeBytes = 2_588_147_712L,
        sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
        license = "Apache-2.0 (Google Gemma 4)",
        summary = "Understands images, speech and text. Fast on phone GPUs; about 2.6 GB.",
        supportsImages = true,
        supportsAudio = true,
    )

    val GEMMA_4_E4B = ModelSpec(
        id = "gemma-4-e4b",
        name = "Gemma 4 E4B (higher quality)",
        fileName = "gemma-4-E4B-it.litertlm",
        url = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
        sizeBytes = 3_659_530_240L,
        sha256 = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",
        license = "Apache-2.0 (Google Gemma 4)",
        summary = "Better descriptions, slower and warmer; about 3.7 GB. Benchmark before relying on it.",
        supportsImages = true,
        supportsAudio = true,
    )

    /**
     * Spark X2.6 1.7B (iFLYTEK SparkLLM, Apache-2.0), LiteRT-LM build by litert-community made for
     * LiteRT-LM 0.19 (our runtime is 0.19.1). Measured by the publisher: 27 tok/s on a Galaxy S26
     * GPU. Spark X2.6 **4B** has no LiteRT-LM build (GGUF / MLX only), so it is not offered.
     */
    val SPARK_X26_1_7B = ModelSpec(
        id = "spark-x2.6-1.7b",
        name = "Spark X2.6 1.7B (planning, faster)",
        fileName = "Spark-X2.6-1.7B_int4-mlp.litertlm",
        url = "https://huggingface.co/litert-community/Spark-X2.6-1.7B/resolve/main/Spark-X2.6-1.7B_int4-mlp.litertlm",
        sizeBytes = 1_705_918_464L,
        sha256 = "c0ce1e9e80a7593c2492ff00d15ca49c182b95c7dfab5c805d4204fa07c14225",
        license = "Apache-2.0 (iFLYTEK SparkLLM)",
        summary = "Lighter planner: quick answers on phone GPUs, simpler plans; about 1.7 GB.",
        supportsImages = false,
        reasoning = true,
        tokensPerSecond = 27f,
    )

    /** Spark X2.5 4B, LiteRT-LM build (tested by its publisher on LiteRT-LM 0.17): the chosen planning model. ~5 tok/s on phones, so its thinking is capped (see OnDeviceLlm). */
    val SPARK_X25_4B = ModelSpec(
        id = "spark-x2.5-4b",
        name = "Spark X2.5 4B (planning, recommended)",
        fileName = "Spark-X2.5-4B_int4.litertlm",
        url = "https://huggingface.co/litert-community/Spark-X2.5-4B/resolve/main/Spark-X2.5-4B_int4.litertlm",
        sizeBytes = 2_482_290_688L,
        sha256 = "0912969b1e7dc6de503d28884ee6611d2b10e1ab6a9c3682457e86b225072a48",
        license = "Apache-2.0 (iFLYTEK SparkLLM)",
        summary = "Thinks edit plans and decisions through (text only). Stronger than the 1.7B but slower: a Smart edit plan takes a few minutes; about 2.5 GB.",
        supportsImages = false,
        reasoning = true,
        tokensPerSecond = 5f,
    )

    /**
     * OpenAI Whisper Tiny (multilingual, Apache-2.0 LiteRT export by litert-community, INT8):
     * speech-to-text with real segment timestamps and language detection, run with Google's
     * LiteRT. Small enough to run alongside nothing else heavy.
     */
    val WHISPER_TINY = ModelSpec(
        id = "whisper-tiny",
        name = "Whisper Tiny (speech, recommended)",
        fileName = "whisper_tiny_30s_i8.tflite",
        url = "https://huggingface.co/litert-community/whisper-tiny/resolve/main/whisper_tiny_30s_i8.tflite",
        sizeBytes = 41_116_288L,
        sha256 = "6748ac565a228c4a00b18d11ea1e2fd7cead3db6fba94e3f0bf35756b13ba4a9",
        license = "Apache-2.0 (OpenAI Whisper)",
        summary = "Captions from speech with exact timings, 99 languages, can translate to English. About 41 MB.",
        supportsImages = false,
        format = "tflite-1",
        speech = true,
    )

    /** Whisper Base: more accurate, about twice as slow. */
    val WHISPER_BASE = ModelSpec(
        id = "whisper-base",
        name = "Whisper Base (speech, more accurate)",
        fileName = "whisper_base_30s_i8.tflite",
        url = "https://huggingface.co/litert-community/whisper-base/resolve/main/whisper_base_30s_i8.tflite",
        sizeBytes = 77_012_960L,
        sha256 = "f6943d9d293138850b729e074057956c664891c57837692b1bac4608c4506cd1",
        license = "Apache-2.0 (OpenAI Whisper)",
        summary = "More accurate captions than Tiny, about twice as slow. About 77 MB.",
        supportsImages = false,
        format = "tflite-1",
        speech = true,
    )

    /**
     * Whisper Medium (MIT weights, int4 LiteRT export by litert-community, same graph interface,
     * 80 mel bins and token ids as Tiny/Base): far better on Hindi and Hinglish, where Tiny and Base
     * mishear words and loop. Slower (about 1–2 minutes per minute of speech on a flagship phone).
     */
    val WHISPER_MEDIUM = ModelSpec(
        id = "whisper-medium",
        name = "Whisper Medium (speech, best for Hindi)",
        fileName = "whisper_medium_30s_i4.tflite",
        url = "https://huggingface.co/litert-community/whisper-medium/resolve/main/whisper_medium_30s_i4.tflite",
        sizeBytes = 664_348_672L,
        sha256 = "4d5a521109aa64383bcb99d1f1951316bce024a916f89683c95579db4f5ffa63",
        license = "MIT (OpenAI Whisper)",
        summary = "Most accurate captions, best for Hindi and Hinglish. Slower than Tiny and Base. About 664 MB.",
        supportsImages = false,
        format = "tflite-1",
        speech = true,
    )

    /** Finds faces and their eyes (YuNet): Auto reframe keeps the face in a vertical frame. */
    val FACE_FINDER = ModelSpec(
        id = "yunet-face",
        name = "Face finder (Auto reframe)",
        fileName = "yunet_fp16.tflite",
        url = "https://huggingface.co/litert-community/YuNet-Face-LiteRT/resolve/main/yunet_fp16.tflite",
        sizeBytes = 256_228L,
        sha256 = "ced5f52bef6e76ad4a66d1055b2b404336ceafbae8eeac8fed6aa9c7b2e4d776",
        license = "BSD-3-Clause (YuNet, libfacedetection)",
        summary = "Turns a landscape video into a vertical one that follows the face. Tiny and fast.",
        supportsImages = true,
        format = "tflite-1",
        tool = true,
    )

    /** Makes small photos sharp at full size (Real-ESRGAN general x4v3). */
    val UPSCALER = ModelSpec(
        id = "real-esrgan-x4v3",
        name = "Photo upscaler (Real-ESRGAN)",
        fileName = "realesr_general_x4v3.tflite",
        url = "https://huggingface.co/litert-community/real-esrgan-x4v3-litert/resolve/main/realesr_general_x4v3.tflite",
        sizeBytes = 3_549_456L,
        sha256 = "6d597b46d812ada42bdde641ec6e78c0ef0b78ff5a825fcfd74b9a1b3bcbe9a4",
        license = "BSD-3-Clause (Real-ESRGAN)",
        summary = "AI upscale for small or blurry photos: up to 4× the detail, so they stay sharp in a 1080p video.",
        supportsImages = true,
        format = "tflite-1",
        tool = true,
    )

    /** Guesses how far away each part of a photo is (MiDaS small): powers 3D zoom. */
    val DEPTH = ModelSpec(
        id = "midas-small",
        name = "Depth (3D photo zoom)",
        fileName = "midas_small_256_fp16.tflite",
        url = "https://huggingface.co/litert-community/MiDaS-small/resolve/main/midas_small_256_fp16.tflite",
        sizeBytes = 33_507_904L,
        sha256 = "bec9bce704789e504ec306196fcb0aabe90fd25c2b9d7db382339741950890ca",
        license = "MIT (MiDaS, Intel ISL)",
        summary = "Gives photos a 3D camera move: the subject comes forward while the background stays back. About 34 MB.",
        supportsImages = true,
        format = "tflite-1",
        tool = true,
    )

    // Order matters: "automatic" picks the first installed planner, so Spark X2.5 4B comes first.
    val ALL: List<ModelSpec> = listOf(
        GEMMA_4_E2B, GEMMA_4_E4B, SPARK_X25_4B, SPARK_X26_1_7B, WHISPER_TINY, WHISPER_BASE, WHISPER_MEDIUM,
        FACE_FINDER, UPSCALER, DEPTH,
    )

    /** Models that see and hear (Gemma). */
    val VISUAL: List<ModelSpec> get() = ALL.filter { !it.reasoning && !it.speech && !it.tool }

    /** Small vision tools used by editor features (face finder, upscaler, depth). */
    val TOOLS: List<ModelSpec> get() = ALL.filter { it.tool }

    /** Planning / reasoning models (Spark). */
    val PLANNERS: List<ModelSpec> get() = ALL.filter { it.reasoning }

    /** Speech-to-text models (Whisper), most accurate first (the automatic choice is the first installed). */
    val SPEECH: List<ModelSpec> get() = ALL.filter { it.speech }.reversed()

    fun byId(id: String?): ModelSpec? = ALL.firstOrNull { it.id == id }
}

/** Pure helpers for downloads (unit-tested). */
object DownloadMath {

    /** Total size from a `Content-Range: bytes 100-199/1000` header, or null. */
    fun totalFromContentRange(header: String?): Long? =
        header?.substringAfterLast('/', "")?.trim()?.toLongOrNull()

    fun fraction(done: Long, total: Long): Float =
        if (total <= 0) 0f else (done.toDouble() / total).toFloat().coerceIn(0f, 1f)

    /** Bytes needed free before starting: the rest of the file plus a 500 MB safety margin. */
    fun requiredFreeBytes(totalBytes: Long, alreadyDownloaded: Long): Long =
        (totalBytes - alreadyDownloaded).coerceAtLeast(0) + 500L * 1024 * 1024

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.ROOT, "%.2f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(java.util.Locale.ROOT, "%.0f MB", bytes / (1L shl 20).toDouble())
        else -> "${bytes / 1024} KB"
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
