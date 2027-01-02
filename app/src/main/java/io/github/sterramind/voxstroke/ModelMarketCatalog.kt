package io.github.sterramind.voxstroke

/**
 * Built-in model entries plus the default address of the remote model-market catalog.
 *
 * Downloadable entries are NOT kept in code: they come from the remote catalog document
 * (`catalog/models.json` in the repository, served at [DEFAULT_CATALOG_URL] or a user
 * configured mirror) and are cached in the app-private directory by
 * [ModelMarketCatalogStore]. Only the models that ship inside the APK assets are listed
 * here — sizes and SHA-256 digests match ModelCatalog.BundledModels and the real asset
 * files, verified against local downloads on 2026-12-25.
 */
internal object ModelMarketCatalog {
    /** Official remote catalog document; can be overridden in the model market settings. */
    const val DEFAULT_CATALOG_URL =
        "https://raw.githubusercontent.com/sterraMind/voxstroke/main/catalog/models.json"

    private fun bundledFile(key: String, relativePath: String, size: Long, sha256: String) = MarketFile(
        key = key,
        relativePath = relativePath,
        urls = emptyList(),
        sizeBytes = size,
        sha256 = sha256,
    )

    /**
     * Models that already ship inside the APK assets. They are listed at the top of the
     * market with a "built in" state instead of a download button. Empty [MarketFile.urls]
     * marks an entry as bundled: the market UI must never offer to download it, and
     * [ModelManager] installs it straight from the app assets.
     */
    val bundled: List<MarketModel> = listOf(
        MarketModel(
            id = "sensevoice-zh-en-ja-ko-yue-int8",
            displayName = "SenseVoice Small 多语种 INT8 (2024-07-17)",
            family = ModelFamily.SENSE_VOICE,
            kind = ModelKind.ASR,
            languages = "中文 / 粤语 / 英语 / 日语 / 韩语",
            description = "Multilingual SenseVoice Small bundled with the app; no download needed.",
            descriptionZh = "应用内置的 SenseVoice Small 多语种模型（2024-07-17），支持中文、粤语、英语、日语、韩语，无需下载。",
            sizeBytes = 239233841L + 315894L + 643854L,
            license = "FunASR Model License v1.1",
            licenseUrl = "https://huggingface.co/FunAudioLLM/SenseVoiceSmall",
            sourceUrl = "https://huggingface.co/FunAudioLLM/SenseVoiceSmall",
            downloadUrl =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/" +
                    "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
            tags = listOf("built-in", "fast", "multilingual"),
            files = listOf(
                bundledFile(
                    "model",
                    "model.int8.onnx",
                    239233841L,
                    "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",
                ),
                bundledFile(
                    "tokens",
                    "tokens.txt",
                    315894L,
                    "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
                ),
                bundledFile(
                    "vad",
                    "silero_vad.onnx",
                    643854L,
                    "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
                ),
            ),
        ),
        MarketModel(
            id = "punct-ct-transformer-zh-en-int8",
            displayName = "CT-Transformer 中英文标点 INT8（内置）",
            family = null,
            kind = ModelKind.PUNCTUATION,
            languages = "中文 / 英语",
            description = "Punctuation restoration model bundled with the app for Chinese and English.",
            descriptionZh = "应用内置的中英文标点恢复模型，无需下载，随应用离线可用。",
            sizeBytes = 75519198L,
            license = "Apache-2.0 (iic/punc_ct-transformer source model card)",
            licenseUrl = "https://modelscope.cn/models/iic/punc_ct-transformer_zh-cn-common-vocab272727-pytorch",
            sourceUrl = "https://modelscope.cn/models/iic/punc_ct-transformer_zh-cn-common-vocab272727-pytorch",
            downloadUrl =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/punctuation-models/" +
                    "sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8.tar.bz2",
            tags = listOf("built-in", "punctuation"),
            files = listOf(
                bundledFile(
                    "model",
                    "model.int8.onnx",
                    75519198L,
                    "65a3fb9f5ad7bfb96bf69e0dc4481df97f6ee60513c1d94ce981ba6effd524b1",
                ),
            ),
        ),
    )
}
