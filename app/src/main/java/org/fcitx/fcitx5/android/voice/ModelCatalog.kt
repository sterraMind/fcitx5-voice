package org.fcitx.fcitx5.android.voice

internal enum class ModelFamily(
    val requiredKeys: List<String>,
    val fileDescriptions: Map<String, String>,
) {
    SENSE_VOICE(
        listOf("model", "tokens", "vad"),
        mapOf(
            "model" to "SenseVoice ONNX model",
            "tokens" to "tokens.txt",
            "vad" to "silero_vad.onnx",
        ),
    ),
    PARAFORMER(
        listOf("model", "tokens", "vad"),
        mapOf(
            "model" to "Paraformer ONNX model",
            "tokens" to "tokens.txt",
            "vad" to "silero_vad.onnx",
        ),
    ),
    WHISPER(
        listOf("encoder", "decoder", "tokens", "vad"),
        mapOf(
            "encoder" to "Whisper encoder ONNX model",
            "decoder" to "Whisper decoder ONNX model",
            "tokens" to "tokens.txt",
            "vad" to "silero_vad.onnx",
        ),
    ),
    FUNASR_NANO(
        listOf("encoderAdaptor", "llm", "embedding", "tokenizer", "vad"),
        mapOf(
            "encoderAdaptor" to "encoder_adaptor.onnx",
            "llm" to "llm.onnx",
            "embedding" to "embedding.onnx",
            "tokenizer" to "tokens.txt",
            "vad" to "silero_vad.onnx",
        ),
    ),
    QWEN3_ASR(
        listOf("convFrontend", "encoder", "decoder", "tokenizer", "vad"),
        mapOf(
            "convFrontend" to "conv_frontend.onnx",
            "encoder" to "encoder.onnx",
            "decoder" to "decoder.onnx",
            "tokenizer" to "tokens.txt",
            "vad" to "silero_vad.onnx",
        ),
    );

    companion object {
        fun fromCode(code: String?): ModelFamily? = entries.firstOrNull { it.name == code }
    }
}

internal enum class ModelKind {
    ASR,
    PUNCTUATION,
}

internal data class CatalogModel(
    val id: String,
    val displayName: String,
    val kind: ModelKind,
    val family: ModelFamily? = null,
    val languages: String = "",
    val description: String = "",
    val license: String = "",
    val sourceUrl: String = "",
    val assetDir: String? = null,
    val files: Map<String, String> = emptyMap(),
    val checksums: Map<String, String> = emptyMap(),
    val isBundled: Boolean = false,
)

internal object BundledModels {
    val SENSE_VOICE = CatalogModel(
        id = "sensevoice-zh-en-ja-ko-yue-int8",
        displayName = "SenseVoice Small multilingual INT8 (2024-07-17)",
        kind = ModelKind.ASR,
        family = ModelFamily.SENSE_VOICE,
        languages = "zh, yue, en, ja, ko",
        description = "Original multilingual SenseVoice Small with mixed-language support and Silero VAD",
        license = "FunASR Model License v1.1",
        sourceUrl = "https://huggingface.co/FunAudioLLM/SenseVoiceSmall",
        assetDir = "models/sensevoice",
        files = mapOf(
            "model" to "model.int8.onnx",
            "tokens" to "tokens.txt",
            "vad" to "silero_vad.onnx",
        ),
        checksums = mapOf(
            "model" to "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",
            "tokens" to "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
            "vad" to "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
        ),
        isBundled = true,
    )

    val PUNCTUATION = CatalogModel(
        id = "punct-ct-transformer-zh-en-int8",
        displayName = "CT-Transformer zh/en punctuation INT8",
        kind = ModelKind.PUNCTUATION,
        languages = "zh, en",
        description = "Offline punctuation restoration for Chinese and English",
        license = "Apache-2.0 (iic/punc_ct-transformer source model card)",
        sourceUrl = "https://modelscope.cn/models/iic/punc_ct-transformer_zh-cn-common-vocab272727-pytorch",
        assetDir = "models/punctuation",
        files = mapOf("model" to "model.int8.onnx"),
        checksums = mapOf(
            "model" to "65a3fb9f5ad7bfb96bf69e0dc4481df97f6ee60513c1d94ce981ba6effd524b1",
        ),
        isBundled = true,
    )

    val ASR_MODELS = listOf(SENSE_VOICE)
}

/**
 * Manifest embedded in a user-imported model ZIP as `manifest.json`.
 * Only flat string fields and a flat `files` object of string paths are supported.
 */
internal data class CustomModelManifest(
    val definition: CatalogModel,
    val checksums: Map<String, String>,
) {
    companion object {
        private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")
        private val STRING_FIELD = Regex("""\"([a-zA-Z]+)\"\s*:\s*\"((?:[^\"\\]|\\.)*)\"""")

        fun parse(json: String): CustomModelManifest {
            val fields = STRING_FIELD.findAll(json).associate { match ->
                unescape(match.groupValues[1]) to unescape(match.groupValues[2])
            }
            val filesBlock = Regex("""\"files\"\s*:\s*\{([^}]*)\}""").find(json)
                ?.groupValues?.get(1)
                ?: error("manifest.json is missing the files object")
            val checksumsBlock = Regex("""\"checksums\"\s*:\s*\{([^}]*)\}""").find(json)
                ?.groupValues?.get(1)
            val files = STRING_FIELD.findAll(filesBlock).associate { match ->
                unescape(match.groupValues[1]) to unescape(match.groupValues[2])
            }
            val checksums = checksumsBlock?.let { block ->
                STRING_FIELD.findAll(block).associate { match ->
                    unescape(match.groupValues[1]) to unescape(match.groupValues[2]).lowercase()
                }
            }.orEmpty()

            val id = fields["id"]?.trim().orEmpty()
            require(ID_PATTERN.matches(id)) { "manifest.json has an invalid id" }
            val family = ModelFamily.fromCode(fields["family"])
                ?: error("manifest.json has an unsupported family: ${fields["family"]}")
            require(!fields["license"].isNullOrBlank()) { "manifest.json must state a license" }
            require(!fields["sourceUrl"].isNullOrBlank()) { "manifest.json must state a sourceUrl" }
            family.requiredKeys.forEach { key ->
                val path = files[key] ?: error("manifest.json is missing required file $key")
                validateRelativePath(path)
            }
            files.values.forEach(::validateRelativePath)
            checksums.keys.forEach { key ->
                require(key in files) { "checksum refers to unknown file key $key" }
                require(Regex("^[0-9a-f]{64}$").matches(checksums.getValue(key))) {
                    "checksum for $key is not a SHA-256 hex digest"
                }
            }
            val definition = CatalogModel(
                id = id,
                displayName = fields["displayName"]?.trim()?.take(80)?.ifBlank { id } ?: id,
                kind = ModelKind.ASR,
                family = family,
                languages = fields["languages"]?.trim().orEmpty(),
                description = fields["description"]?.trim().orEmpty(),
                license = fields["license"]!!.trim(),
                sourceUrl = fields["sourceUrl"]!!.trim(),
                files = files,
                checksums = checksums,
                isBundled = false,
            )
            return CustomModelManifest(definition, checksums)
        }

        internal fun validateRelativePath(path: String) {
            require(path.isNotBlank()) { "manifest.json contains an empty file path" }
            require(!path.startsWith("/") && !path.startsWith("\\")) { "Absolute file path is not allowed: $path" }
            require(!path.split('/', '\\').contains("..")) { "Parent directory is not allowed: $path" }
            require(!path.contains('\u0000')) { "Invalid character in file path" }
        }

        private fun unescape(value: String): String = value
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
    }
}
