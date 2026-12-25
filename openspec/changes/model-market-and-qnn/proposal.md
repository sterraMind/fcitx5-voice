# Proposal: Model Market, Safe NPU Acceleration, Post-processing Controls, and Debug Sessions (v0.4.0)

## Why
Users on 测试机 B reported the keyboard input view renders as a blank/black panel, want an in-app model market with one-tap downloads instead of manual ZIP packaging, requested NPU/QNN support with CPU fallback when unsupported, and asked for reliable punctuation modes, auto-correction, capitalization, and opt-in local debug records.

## Scope
1. Fix keyboard UI rendering: wrap UI context with explicit app theme and real display density (`wrapUiTheme`, `AppCompatDelegate.setDefaultNightMode`).
2. Model market (`ModelMarketCatalog`, `ModelDownloadManager`, `ModelMarketActivity`): downloadable SenseVoice Small, Paraformer Mandarin, Paraformer Mandarin/Cantonese/English, Whisper Tiny multilingual, FunASR Nano 2025-12; per-file SHA-256 verification, cancel/retry/delete, license/source confirmation before download; declare `INTERNET` strictly for user-initiated downloads.
3. Inference providers (`InferenceProvider`): `cpu`, `nnapi`, `qnn` options; never pass `provider="qnn"` to native code unless a real QNN context binary plus `libQnnHtp.so`/`libQnnSystem.so` are present (sherpa-onnx calls `_Exit(-1)` on QNN failure); otherwise fall back to CPU. Apply configured `numThreads` to ASR config.
4. FunASR Nano and Whisper/Paraformer offline config correctness: tokenizer directory containing `vocab.json`, `merges.txt`, `tokenizer.json`; default prompt parameters (`systemPrompt="You are a helpful assistant."`, `userPrompt="语音转写："`, `maxNewTokens=512`, `temperature=1e-6f`, `topP=0.8f`, `seed=42`, `itn=true`, `language=""` for auto).
5. Post-processing controls: punctuation mode (`off`/`auto`/`smart`), capitalization (`as_spoken`/`sentence`/`lowercase`/`uppercase`), separate auto-correction switch; `TextNormalizer` must not corrupt URLs or English periods.
6. Opt-in local debug sessions (`DebugRecorder`, `DebugSessionsActivity`): store audio, raw transcript, and post-processed text in app-private storage only when debug mode is enabled; view, share via FileProvider, delete individual or all; never upload.

## Non-goals
- Cloud ASR or audio upload to servers.
- Bundling proprietary Qualcomm QNN libraries into the APK without redistribution rights; QNN runs only with user-supplied context binaries/libraries.
