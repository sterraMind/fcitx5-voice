# Changelog

## 0.2.0 (versionCode 9) — 2026-12-24

### Added

- Local ZIP model import and model selection in Settings, with manifest validation, SHA-256 verification, and uninstall support.
- Automatic punctuation using the bundled CT-Transformer zh-en INT8 model, with a settings switch.
- Configurable auto-correction rules (`from=>to`) and text normalization through `TextPostProcessor` and `TextNormalizer`.
- Recognition engine support for `SENSE_VOICE`, `PARAFORMER`, `WHISPER`, `FUNASR_NANO`, and `QWEN3_ASR` model families.
- `scripts/package-model.py` helper and `docs/model-packages.md` for building importable model ZIP packages.

### Changed

- Application package renamed to `org.fcitx.fcitx5.android.voice`.
- Settings now rebuild the recognizer when the selected model, punctuation, language, or decoding options change.
- Gradle build directory can be redirected with `-PvoiceBuildRoot=<path>` or `VOICE_BUILD_ROOT` for environments where AAPT2 cannot use the default workspace path.
- Updated sherpa-onnx dependency to `v1.13.8` and updated third-party notices.

### Fixed

- Imported model checksums are retained in the model catalog and verified again when the model is loaded.
- ZIP import enforces the package size limit against the actual bytes copied.
- Dark-theme secondary button text contrast and system-bar scrolling on the settings and info screens.
