package org.fcitx.fcitx5.android.voice

/**
 * Curated downloadable models for the in-app model market.
 * Every size and SHA-256 was verified against Hugging Face file metadata and local downloads on 2026-12-25.
 */
internal object ModelMarketCatalog {
    private const val VAD_SHA256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"
    private const val VAD_SIZE = 643854L

    private fun hfFile(repo: String, repoPath: String, key: String, relativePath: String, size: Long, sha256: String) =
        MarketFile(
            key = key,
            relativePath = relativePath,
            urls = listOf(
                "https://huggingface.co/$repo/resolve/main/$repoPath",
                "https://hf-mirror.com/$repo/resolve/main/$repoPath",
            ),
            sizeBytes = size,
            sha256 = sha256,
        )

    private fun vadFile() = MarketFile(
        key = "vad",
        relativePath = "silero_vad.onnx",
        urls = listOf(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
        ),
        sizeBytes = VAD_SIZE,
        sha256 = VAD_SHA256,
    )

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
     * Sizes and SHA-256 digests match ModelCatalog.BundledModels and the real asset files.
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

    val models: List<MarketModel> = listOf(
        MarketModel(
            id = "sensevoice-zh-en-ja-ko-yue-int8-20250909",
            displayName = "SenseVoice Small 2025-09 (INT8)",
            family = ModelFamily.SENSE_VOICE,
            kind = ModelKind.ASR,
            languages = "中文 / 粤语 / 英语 / 日语 / 韩语",
            description = "Updated 2025-09 multilingual SenseVoice Small release with mixed-language support.",
            descriptionZh = "2025 年 9 月更新的 SenseVoice Small 多语种版本，支持中英混合识别与粤语，体积小巧。",
            sizeBytes = 238075295L,
            license = "Upstream model license (see source link)",
            licenseUrl = "https://huggingface.co/FunAudioLLM/SenseVoiceSmall",
            sourceUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09",
            tags = listOf("fast", "multilingual", "cantonese"),
            files = listOf(
                hfFile(
                    "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09",
                    "model.int8.onnx",
                    "model",
                    "model.int8.onnx",
                    237115547L,
                    "12ca1a2ae7ecf3e0019ef2822307ee0b5cadc9196569e379b4c4026f8205276d",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09",
                    "tokens.txt",
                    "tokens",
                    "tokens.txt",
                    315894L,
                    "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
                ),
                vadFile(),
            ),
        ),
        MarketModel(
            id = "paraformer-zh-cantonese-en-int8",
            displayName = "Paraformer 普通话+粤语+英语三语 (INT8)",
            family = ModelFamily.PARAFORMER,
            kind = ModelKind.ASR,
            languages = "普通话 / 粤语 / 英语",
            description = "Offline Paraformer trilingual model for Mandarin, Cantonese, and English.",
            descriptionZh = "FunASR Paraformer 三语模型，同时覆盖普通话、粤语和英语，支持 App 内置标点恢复与 ITN。",
            sizeBytes = 245446937L,
            license = "Upstream model license (see source link)",
            licenseUrl = "https://github.com/modelscope/FunASR",
            sourceUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-paraformer-trilingual-zh-cantonese-en",
            tags = listOf("cantonese", "fast"),
            files = listOf(
                hfFile(
                    "csukuangfj/sherpa-onnx-paraformer-trilingual-zh-cantonese-en",
                    "model.int8.onnx",
                    "model",
                    "model.int8.onnx",
                    244684152L,
                    "eb3cdd288f535cf73258f491cdd7d68ad5a00aee135c0bba4c0884ea8d926144",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-paraformer-trilingual-zh-cantonese-en",
                    "tokens.txt",
                    "tokens",
                    "tokens.txt",
                    118931L,
                    "8e4593d7a2eb2404ff82976b5494265e9a06283ca4d5e8605bf7b4fed557a492",
                ),
                vadFile(),
            ),
        ),
        MarketModel(
            id = "paraformer-zh-int8-20251007",
            displayName = "Paraformer 中文优化版 2025-10 (INT8)",
            family = ModelFamily.PARAFORMER,
            kind = ModelKind.ASR,
            languages = "中文（普通话）",
            description = "Offline Paraformer Mandarin INT8 build (2025-10-07) for fast Chinese dictation.",
            descriptionZh = "2025 年 10 月更新的 Paraformer 中文普通话离线模型，中文识别速度快、延迟低。",
            sizeBytes = 239149539L,
            license = "Upstream model license (see source link)",
            licenseUrl = "https://github.com/modelscope/FunASR",
            sourceUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-paraformer-zh-int8-2025-10-07",
            tags = listOf("fast", "mandarin"),
            files = listOf(
                hfFile(
                    "csukuangfj/sherpa-onnx-paraformer-zh-int8-2025-10-07",
                    "model.int8.onnx",
                    "model",
                    "model.int8.onnx",
                    238429929L,
                    "53813ee1d41722cc6370a571c887e6d0b391d25b8312cf714a31af85ea603812",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-paraformer-zh-int8-2025-10-07",
                    "tokens.txt",
                    "tokens",
                    "tokens.txt",
                    75756L,
                    "59aba8873a2ed1e122c25fee421e25f283b63290efbde85c1f01a853d83cb6e6",
                ),
                vadFile(),
            ),
        ),
        MarketModel(
            id = "whisper-tiny-multilingual-int8",
            displayName = "Whisper Tiny 多语种 (INT8)",
            family = ModelFamily.WHISPER,
            kind = ModelKind.ASR,
            languages = "英语 / 中文 / 日语 / 韩语等 90+ 语言",
            description = "Lightweight OpenAI Whisper Tiny multilingual model for quick testing.",
            descriptionZh = "OpenAI Whisper Tiny 多语种量化版，体积小、下载快，适合轻量设备与快速体验多语言识别。",
            sizeBytes = 104253757L,
            license = "MIT (OpenAI Whisper)",
            licenseUrl = "https://github.com/openai/whisper/blob/main/LICENSE",
            sourceUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny",
            tags = listOf("small", "multilingual", "english"),
            files = listOf(
                hfFile(
                    "csukuangfj/sherpa-onnx-whisper-tiny",
                    "tiny-encoder.int8.onnx",
                    "encoder",
                    "tiny-encoder.int8.onnx",
                    12937772L,
                    "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-whisper-tiny",
                    "tiny-decoder.int8.onnx",
                    "decoder",
                    "tiny-decoder.int8.onnx",
                    89855401L,
                    "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-whisper-tiny",
                    "tiny-tokens.txt",
                    "tokens",
                    "tiny-tokens.txt",
                    816730L,
                    "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
                ),
                vadFile(),
            ),
        ),
        MarketModel(
            id = "whisper-small-multilingual-int8",
            displayName = "Whisper Small 多语种 (INT8)",
            family = ModelFamily.WHISPER,
            kind = ModelKind.ASR,
            languages = "英语 / 中文 / 日语 / 韩语等 90+ 语言",
            description = "OpenAI Whisper Small multilingual INT8 model with strong English accuracy.",
            descriptionZh = "OpenAI Whisper Small 多语种量化版，英语识别准确度高，支持多语种自动检测。",
            sizeBytes = 376129181L,
            license = "MIT (OpenAI Whisper)",
            licenseUrl = "https://github.com/openai/whisper/blob/main/LICENSE",
            sourceUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small",
            tags = listOf("english", "multilingual"),
            files = listOf(
                hfFile(
                    "csukuangfj/sherpa-onnx-whisper-small",
                    "small-encoder.int8.onnx",
                    "encoder",
                    "small-encoder.int8.onnx",
                    112442483L,
                    "4cbe7b22fa9026b843b60a68640c747de05bafb1a11b57edc0e66c232d9f33a9",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-whisper-small",
                    "small-decoder.int8.onnx",
                    "decoder",
                    "small-decoder.int8.onnx",
                    262226114L,
                    "acad50b5c782696e91b55914cc5ab4f756f1532f76e22aa6fc615f39fb69a8ee",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-whisper-small",
                    "small-tokens.txt",
                    "tokens",
                    "small-tokens.txt",
                    816730L,
                    "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
                ),
                vadFile(),
            ),
        ),
        MarketModel(
            id = "funasr-nano-int8-20251230",
            displayName = "FunASR Nano 2025-12 (INT8)",
            family = ModelFamily.FUNASR_NANO,
            kind = ModelKind.ASR,
            languages = "中文（含 7 种方言、26 种口音）/ 英语 / 日语",
            description = "Tongyi Lab FunASR-Nano-2512: next-generation Mandarin, dialect, and accent recognition.",
            descriptionZh = "阿里通义实验室 2025 年 12 月新一代 FunASR-Nano-2512 模型，原生支持 7 种方言、26 种地域口音及中英日识别。模型约 1 GB，首次加载较慢。",
            sizeBytes = 1010248915L,
            license = "Apache-2.0",
            licenseUrl = "https://huggingface.co/FunAudioLLM/Fun-ASR-Nano-2512",
            sourceUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
            tags = listOf("large", "dialects", "mandarin", "english"),
            files = listOf(
                hfFile(
                    "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
                    "encoder_adaptor.int8.onnx",
                    "encoderAdaptor",
                    "encoder_adaptor.int8.onnx",
                    237792748L,
                    "f36dea2e30fbc33b5db1d7a7265cc976c5e5586c77b042d5adb1ad27c72db422",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
                    "llm.int8.onnx",
                    "llm",
                    "llm.int8.onnx",
                    600356593L,
                    "dfbf9aa3be41bccc257587f151e15c63fbe1b549f2b517f5ccd5bdce3bf4322a",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
                    "embedding.int8.onnx",
                    "embedding",
                    "embedding.int8.onnx",
                    155584380L,
                    "95e61cd0c9c3b9543339a4cf973c95c116815e745ccc1e0285cbd81f76d18644",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
                    "Qwen3-0.6B/tokenizer.json",
                    "tokenizer",
                    "Qwen3-0.6B/tokenizer.json",
                    11422654L,
                    "aeb13307a71acd8fe81861d94ad54ab689df773318809eed3cbe794b4492dae4",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
                    "Qwen3-0.6B/vocab.json",
                    "vocab",
                    "Qwen3-0.6B/vocab.json",
                    2776833L,
                    "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910",
                ),
                hfFile(
                    "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30",
                    "Qwen3-0.6B/merges.txt",
                    "merges",
                    "Qwen3-0.6B/merges.txt",
                    1671853L,
                    "8831e4f1a044471340f7c0a83d7bd71306a5b867e95fd870f74d0c5308a904d5",
                ),
                vadFile(),
            ),
        ),
    )
}
