# Fcitx5 Voice

[English](README.md) | [简体中文](README.zh-CN.md)

## Closed testing (Alpha)

1. Join the tester Google Group with your **Google account**: **stormrisebeta@googlegroups.com**
2. Open the Closed testing link below, opt in, then install from Google Play

[![Get it on Google Play](docs/play-store/google-play-badge-en.png)](https://play.google.com/apps/testing/org.fcitx.fcitx5.android.voice)

| Join method | Link |
|---|---|
| **Tester Google Group** | stormrisebeta@googlegroups.com |
| **Join on the web** | https://play.google.com/apps/testing/org.fcitx.fcitx5.android.voice |
| **Join on Android** | https://play.google.com/store/apps/details?id=org.fcitx.fcitx5.android.voice |

> You must join the Google Group before the Play testing links work. `arm64-v8a` devices only.

Offline voice IME for Android, powered by sherpa-onnx, Silero VAD, and local ASR models. Version `0.2.0` adds user-imported models, automatic punctuation, and configurable auto-correction.

This project is **not a Fcitx5 addon** and does not modify Fcitx5 Android. It is an independent standard Android `InputMethodService`. Fcitx5 discovers it through `android:imeSubtypeMode="voice"` and can switch to it from its voice-input button.

> [!IMPORTANT]
> This is an unofficial project and is not affiliated with Fcitx, SenseVoice, FunASR, Google, Android, Linux, or their owners. The repository source is Apache-2.0, but downloaded runtimes and model weights remain under separate terms. Do not redistribute a generated APK until the [binary release checklist](docs/release-checklist.md#public-apk-or-app-store-release) is complete.

![Voice input panel](docs/screenshots/sensevoice-ime-panel.png)

## Architecture

```text
Fcitx5 / Android IME switcher
        ↓
VoiceInputMethodService (main thread: lifecycle, UI, InputConnection)
        ├── PcmAudioRecorder (dedicated AudioRecord thread)
        ├── SherpaAsrEngine (single ASR executor: Silero VAD + offline decode)
        ├── PunctuationProcessor (optional CT-Transformer punctuation)
        └── TextPostProcessor / TextNormalizer (ITN and auto-correction)
                ↓
        sherpa-onnx v1.13.8 + Silero VAD + bundled or imported local model
                ↓
        InputConnection.commitText() per completed speech segment
```

- Audio: 16 kHz, mono, signed PCM16. Recording has no length limit; the no-segment fallback keeps only the latest 30 seconds.
- ASR: Silero VAD probabilities are evaluated every 512 samples and passed through a tested local endpoint state machine, followed by non-streaming decode for each completed speech segment. This provides pause-delimited incremental commits, not model-level partial results. The engine supports `SENSE_VOICE`, `PARAFORMER`, `WHISPER`, `FUNASR_NANO`, and `QWEN3_ASR` model families.
- Post-processing: when punctuation is enabled, punctuation is predicted with the bundled CT-Transformer model; ITN and user-defined correction rules are applied through the text post-processor.
- ABI: `arm64-v8a` only.
- Android: `minSdk 28`, `targetSdk 36`.
- Network: speech recognition runs 100% on-device. The APK requests `android.permission.INTERNET` only for downloading models the user selects in **Settings → Model Market**; users can also import local ZIP packages without network access.

See [docs/architecture.md](docs/architecture.md) for lifecycle and resource details.

## Supported languages

The released upstream SenseVoiceSmall checkpoint supports speech recognition and language identification for:

| Language | Code |
|---|---|
| Mandarin Chinese | `zh` |
| Cantonese | `yue` |
| English | `en` |
| Japanese | `ja` |
| Korean | `ko` |

Upstream also exposes `auto` for language identification and `nospeech` as a control option. The app bundles the original multilingual `2024-07-17` SenseVoiceSmall checkpoint for this five-language list. The app defaults to automatic language identification (`auto`), and its launcher settings page can select `auto`, `zh`, `yue`, `en`, `ja`, or `ko`. The Android voice-IME subtype remains `zh_CN` for Fcitx5 discovery and does not restrict the recognizer setting.

## Requirements

- JBR 25.0.2 (the Android bytecode target remains JVM 17)
- Gradle Wrapper 9.5.0
- Android Gradle Plugin 9.3.2
- Android SDK platform 36 and Build Tools 36.0.0
- Android `arm64-v8a` device
- ADB for installation and diagnostics

Use JBR 25.0.2 as the Gradle JVM in IntelliJ IDEA and for command-line builds.

## Prepare fixed local ASR dependencies

Gradle resolves sherpa-onnx `v1.13.8` from [JitPack](https://k2-fsa.github.io/sherpa/onnx/java-api/anroid-java.html) at build time. Models and tokens are deliberately not tracked in Git. Review [third-party terms](THIRD_PARTY_NOTICES.md), then prepare the exact pinned model artifacts before building:

```bash
./scripts/prepare-local-asr.sh
```

The script downloads only local model inputs and verifies all hashes before copying them into ignored directories:

| Artifact | Pinned version | SHA-256 |
|---|---|---|
| SenseVoice archive | `2024-07-17 INT8` | `7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e` |
| `model.int8.onnx` | `2024-07-17 INT8` | `c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51` |
| `tokens.txt` | `2024-07-17` | `f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc` |
| Silero VAD | `silero_vad.onnx` | `9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6` |

The app pins sherpa-onnx [`v1.13.8`](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.8) from JitPack. Newer sherpa-onnx releases exist; upgrading requires a separate model and device regression pass. The bundled model uses the `2024-07-17` standard CPU INT8 archive of the original [FunAudioLLM SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) multilingual checkpoint (zh, yue, en, ja, ko), licensed under the [FunASR Model Open Source License Agreement v1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE). It replaces the earlier Cantonese fine-tune that caused uppercase-only English output.

Model post-processing keeps ASR-native English casing and ITN punctuation for English (single Latin words never get a forced trailing period), runs CT-Transformer punctuation restoration on Chinese and mixed Chinese-English text (with example correction rule `time out=>timeout` for common split terms), and applies user replacement rules when automatic correction is enabled.

GitHub Releases publishes a standalone release APK with models bundled inside (`-PbundleModelsInRelease=true`), so no Play asset pack or model download is needed at first launch. Default local release builds keep using the install-time asset pack unless `-PbundleModelsInRelease=true` is passed.

## Build

```bash
export JAVA_HOME="/path/to/jbr-25.0.2"
export ANDROID_SDK_ROOT="/path/to/Android/Sdk"
export ANDROID_HOME="$ANDROID_SDK_ROOT"

./scripts/prepare-local-asr.sh
./gradlew --no-daemon test lintDebug assembleDebug assembleRelease
```

Debug APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

`assembleRelease` creates an unsigned local release build. Public binary distribution is intentionally disabled in CI until the model and native-runtime notice requirements are complete.

## Install and enable

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable org.fcitx.fcitx5.android.voice/.VoiceInputMethodService
```

Grant microphone permission from the launcher permission screen or when prompted. Then enable the IME in Android keyboard settings if required.

## Settings

Open **Fcitx5 Voice** from the Android launcher. The settings page provides:

- recognition model: bundled SenseVoice or an imported model, with import and uninstall actions;
- automatic punctuation;
- inverse text normalization (ITN) for written-form numbers and similar text;
- auto-correction and custom `from=>to` replacement rules;
- recognition language: automatic, Mandarin, Cantonese, English, Japanese, or Korean;
- three voice-activity sensitivity presets;
- endpoint silence of 0.5, 0.7, 1.0, or 1.5 seconds;
- microphone permission status and request action.

Settings are stored in app-private preferences. They are applied by safely rebuilding the local recognizer the next time the voice input panel opens; no network access is involved.

## Enable Fcitx5 voice input

1. Open Fcitx5 Android settings.
2. Enable **显示语音输入按钮**.
3. Select **Fcitx5 Voice** as the voice input method if the preference is shown.
4. Open a non-password text field and tap the Fcitx5 voice button.

The voice panel supports:

- tap microphone to start, tap again to stop;
- hold microphone to record, release to stop;
- while recording, a speech segment is recognized and inserted after the configured endpoint silence (about 700 ms by default); recording then continues for the next segment;
- top-left keyboard icon to return to the previous IME (or open the IME picker when Android has no previous-IME history);
- top-right backspace icon to delete the current selection or previous character.

## Model installation

The pinned SenseVoice, token, and VAD files live in the `sensevoice_models` install-time Play Asset Delivery pack. Debug APKs still include the same files from that pack directory. On first use they are copied through a staging directory into app-private storage, verified against fixed SHA-256 values, atomically installed, and marked read-only. A missing or modified file prevents ASR initialization and produces a visible error instead of falling back to a network service.

The bundled punctuation model is `models/punctuation/model.int8.onnx` (CT-Transformer zh-en INT8). To use a different ASR model, build a local ZIP package with `manifest.json` and import it from **识别模型 → 导入模型包（ZIP）**. See [docs/model-packages.md](docs/model-packages.md) for the manifest schema, required file roles, checksum rules, and the `scripts/package-model.py` helper. Imported models are stored in app-private storage and verified again when loaded; the app does not download models at runtime.

## Offline guarantee

- `INTERNET` is used solely for user-initiated model market downloads; no audio or transcripts are ever uploaded.
- No HTTP, WebSocket, telemetry, cloud ASR, or runtime model download path.
- Audio remains in bounded in-memory VAD and 30-second fallback buffers and is discarded after recognition.
- Transcripts are committed only to the active Android `InputConnection` and are not logged verbatim.

## Known limitations

- The development APK is large because it embeds the roughly 228 MiB INT8 model plus the punctuation model.
- Automatic language identification is the default. Automatic and explicit five-language modes are available in settings, but recognition quality depends on the selected model.
- SenseVoice remains an offline model: there are no word-by-word partial results or composing text. Incremental commits occur only after VAD finds a speech endpoint.
- VAD minimum speech (about 256 ms), pre-roll (about 224 ms), and maximum segment (15 seconds) remain fixed. Sensitivity and endpoint silence are configurable. If VAD produces no segment, explicit stop falls back to one full-recording decode so captured speech is not lost.
- Imported models run on CPU with one thread and greedy decoding; NPU acceleration and ASR hotword biasing are not implemented. Auto-correction is rule-based and configurable, not an LLM rewrite.
- Only `arm64-v8a` is packaged.
- Public binary release still requires the documented legal, signing, package-inspection, and manual-device gates.

## Google Play release

Store listing copy, graphics, and upload steps live in [`docs/google-play-listing.md`](docs/google-play-listing.md). Build a signed AAB with:

```bash
./scripts/create-upload-keystore.sh   # once before the first release
./scripts/package-release.sh
./scripts/verify-release-package.sh   # permission and ABI inspection
```

Upload `app/build/outputs/bundle/release/app-release.aab`. Complete the manual device matrix in [`docs/manual-test.md`](docs/manual-test.md) before publishing. See **Closed testing (Alpha)** at the top for the install links.

## License and upstream attribution

Fcitx5 Voice is a fork and derivative work of [**Fcitx5 SenseVoice**](https://github.com/stormrise/fcitx5-sensevoice) (Copyright 2026 stormrise, licensed under Apache-2.0). It adds custom model import, punctuation restoration, and user correction rules, and renames the application package to `org.fcitx.fcitx5.android.voice`.

Original source and documentation are licensed under the [Apache License 2.0](LICENSE), copyright 2026 stormrise. All original copyright notices, [`NOTICE`](NOTICE), and third-party attributions for `sherpa-onnx`, ONNX Runtime, Silero VAD, and bundled speech models are preserved in full. Third-party runtimes and models are not relicensed; see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

The launcher icon uses original vector artwork. Product names and marks belong to their respective owners; Apache-2.0 grants no trademark rights.

## Project policies

- [Contributing](CONTRIBUTING.md)
- [Privacy](PRIVACY.md)
- [Security reporting](SECURITY.md)
- [Release checklist](docs/release-checklist.md)
- [Changelog](CHANGELOG.md)
- [Model packages](docs/model-packages.md)
