# Tasks: Model Market and NPU (v0.4.0)

- [x] 1. Diagnose keyboard input view theme/density and apply `wrapUiTheme` fix
- [x] 2. Implement model market catalog, download manager, market activity, and Settings entries
- [x] 3. Add `InferenceProvider` with QNN preflight validation and safe CPU fallback
- [x] 4. Fix offline recognizer configs (FunASR Nano tokenizer dir/defaults, Whisper/Paraformer, numThreads, provider)
- [x] 5. Extend TextNormalizer punctuation/URL safety and wire punctuation modes and capitalization in TextPostProcessor
- [x] 6. Wire DebugRecorder into VoiceInputMethodService and build debug sessions UI with FileProvider export
- [x] 7. Update strings (en/zh/ja/ko), privacy policy, attribution, README, architecture, changelog
- [x] 8. Run unit tests and lint, install debug APK on 测试机 B and 测试机 A
- [x] 9. Verify on 测试机 A: keyboard UI renders in a real text field, market downloads and installs a model (`whisper-tiny-multilingual-int8`), recognition works across punctuation modes and Whisper, NPU/QNN fallback works without crash; 测试机 B verified for offline model self-test + NPU fallback + APK install (keyboard UI check on 测试机 B deferred due to ColorOS ADB IME injection restriction)
- [x] 10. Commit and push to remote, report results with logs and screenshots
