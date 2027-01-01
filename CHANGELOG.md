# Changelog

## Unreleased

## 0.6.1 (versionCode 15) — 2027-01-02

### Fixed

- Privacy and network wording in `README.md`, `README.zh-CN.md`, `PRIVACY.md`, the bundled `privacy_policy.txt`, `docs/architecture.md`, and `docs/google-play-listing.md` no longer claims that transcripts are never uploaded. Both optional network features are now documented with their default-off state: Cloud LLM refinement POSTs recognized text to the endpoint the user configures, and the local ASR server accepts inbound audio from other devices.
- `LEGAL` regression test `LegalAssetsTest.privacyDocumentsDiscloseOptionalNetworkFeatures` fails if any of those documents drops the disclosure or reintroduces the contradicted wording.

### Added

- `docs/issue-triage-sop.md`: how each external issue is verified, triaged into doc fix / code fix / feature evaluation / need-more-info, answered, and closed, with the external references used for this decision.

## 0.6.0 (versionCode 14) — 2027-01-02

### Added

- Optional local ASR HTTP service (off by default): a foreground service exposing `GET /health` and `POST /v1/audio/transcriptions` over the tailnet, with a Bearer token generated in settings. Audio is decoded in memory and never written to disk.
- Model residency setting: keep engines resident, release when the panel closes, or release after 5 or 30 minutes. Releasing engines now triggers a one-time native ONNX memory purge.

### Changed

- New launcher icon: an orange speech bubble holding a microphone, centred in the adaptive icon safe zone.
- The space key glyph is now a wide rounded bracket centred on the key.
- Silent recordings no longer reach the ASR model: the fallback decode path requires at least two VAD speech frames, so short silent sessions produce no text.

### Fixed

- The local ASR service switch in settings now reflects the real service state after the process is force-stopped or the service is stopped from the notification.
- Release builds no longer fail in R8 on JDK classes referenced by Ktor that do not exist on Android.
- The full v0.5.0 brand rename and Fcitx5/SenseVoice attribution remain in place; the applicationId is still `io.github.sterramind.voxstroke`. Installs as a new app next to the old Fcitx5 Voice build; uninstall the old build and re-enable the keyboard.

## 0.4.1 (versionCode 12) — 2026-12-25

### Fixed

- Model downloads now run under a `dataSync` foreground service, so they keep going while the screen is off or the app is in the background. On MIUI 14 the download thread used to lose network access about six minutes after screen-off (`standby-deny` firewall rule) and retries failed with `Unable to resolve host`.
- Cancelling a download now takes a single tap: the job is removed and its connection closed immediately, the card returns to "Download and install" right away, and the foreground notification is dismissed.
- Transient download failures (DNS, refused or reset connections, read timeouts, TLS handshake, HTTP 5xx) are retried up to three times with increasing delay instead of failing the whole download on the first mirror.
- Files that already finished downloading are no longer re-downloaded when a multi-file model is retried; partial `.part` files resume with HTTP Range.
- Storage is checked before a download starts (model size plus 64 MiB); the user is told how much space is needed and how much is free instead of failing mid-way.
- Download and delete confirmation dialogs now use Material 3 (`MaterialAlertDialogBuilder`) with rounded corners and themed buttons.

## 0.4.0 (versionCode 11) — 2026-12-25

### Added

- Model market with one-tap download, SHA-256 verification, resume, cancel, delete, and switching for SenseVoice Small, Paraformer (Mandarin and Mandarin/Cantonese/English), Whisper Tiny multilingual, and FunASR Nano 2025-12 (dialects and accents), plus local ZIP import and a link to open the upstream model page.
- Declared `INTERNET` permission used strictly for user-initiated model downloads; speech recognition stays 100% on-device and model license/source is shown before download.
- Optional NPU acceleration (`cpu`, `qnn`, `nnapi`) with automatic fallback to CPU when NPU execution is unavailable.
- Punctuation modes (`off`, `auto`, `smart`), capitalization modes (`as_spoken`, `sentence`, `lowercase`, `uppercase`), and a separate auto-correction switch with editable `from=>to` rules.
- Optional debug recording of recognition sessions (audio, raw transcript, post-processed text) stored only in the app's private directory, with a viewer to inspect, share, or delete sessions. Off by default.

### Fixed

- Keyboard view theme/density wrapper so the input view renders correctly instead of showing a blank or solid-colored panel.
- Offline engine configuration for FunASR Nano (prompt parameters, tokenizer directory layout with `vocab.json`, `merges.txt`, and `tokenizer.json` together, and language auto-detection), Whisper (`tokens`, language, threads), and Paraformer (`tokens`, threads), with per-model thread and provider settings applied.

## 0.3.0 (versionCode 10) — 2026-12-24

### Added

- Standalone GitHub Release APK option (`-PbundleModelsInRelease=true`) that bundles ASR and punctuation model assets inside the release APK instead of using a Play asset pack.
- Automated GitHub Release workflow (`.github/workflows/release.yml`) that prepares pinned models, runs tests and lint, builds a signed standalone release APK, and publishes it on tag pushes (`v*`) or manual runs.

### Changed

- Bundled ASR model switched from the `2025-09-09` Cantonese fine-tune (`ASLP-lab/WSYue-ASR`) to the original multilingual `2024-07-17` FunAudioLLM `SenseVoiceSmall` INT8 checkpoint (FunASR Model Open Source License Agreement v1.1), fixing uppercase-only English output and improving Chinese-English mixed speech.
- CI now downloads the pinned CT-Transformer punctuation model as well, so `assembleRelease` asset-pack builds are complete.

### Fixed

- English punctuation handling: single Latin words no longer get a forced trailing period; English sentences keep ASR-native casing and ITN punctuation instead of being rewritten with Chinese CT-Transformer marks.
- Project home and security advisory links in Settings and privacy documents now point to `sterraMind/fcitx5-voice` (upstream attribution remains in README/LICENSE/NOTICE).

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
