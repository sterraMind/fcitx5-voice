# Voxstroke

[English](README.md) | [简体中文](README.zh-CN.md)

Android offline voice input method (IME) forked from [Fcitx5 SenseVoice](https://github.com/stormrise/fcitx5-sensevoice), maintained at **[sterraMind/voxstroke](https://github.com/sterraMind/voxstroke)**. The project was formerly called Fcitx5 Voice and was renamed to Voxstroke on 2026-12-29.

Current release: **0.4.1** (versionCode 12). Download the signed standalone APK from [GitHub Releases](https://github.com/sterraMind/voxstroke/releases/latest). The APK bundles the ASR and punctuation models, so no first-launch download is needed. Only `arm64-v8a` devices on Android 9 (API 28) or newer are supported.

> [!IMPORTANT]
> This is an unofficial project and is not affiliated with Fcitx, SenseVoice, FunASR, Google, or Android. Original source code is Apache-2.0; bundled and downloadable models and native runtimes keep their own licenses. See [License and upstream attribution](#license-and-upstream-attribution).

![Voice input panel](docs/screenshots/sensevoice-ime-panel.png)

## What this fork adds

Compared with upstream Fcitx5 SenseVoice:

- **Bundled original SenseVoiceSmall**: the 2024-07-17 multilingual INT8 checkpoint (zh, yue, en, ja, ko) replaces the Cantonese fine-tune, fixing uppercase-only English output and improving Chinese-English mixed speech. Punctuation uses the CT-Transformer zh-en INT8 model.
- **Model market**: download models directly in the app with SHA-256 verification, resume, one-tap cancel, automatic retry, storage checks, and Material 3 confirmation dialogs. Also supports importing local ZIP model packages.
- **Hardware acceleration options**: CPU, QNN, and NNAPI providers with automatic CPU fallback. Standard ONNX models stay on CPU unless a precompiled QNN context binary and QNN libraries are supplied; NNAPI is available but was slower than CPU in our benchmark (see [Known limitations](#known-limitations)).
- **Text post-processing modes**: punctuation (`smart`, `auto`, `off`), capitalization (`as_spoken`, `sentence`, `lowercase`, `uppercase`), ITN, and user-defined `from=>to` auto-correction rules.
- **Debug recording (off by default)**: optionally records the session audio, raw ASR text, and final text to app-private storage, with an in-app viewer to share or delete sessions. Nothing is uploaded.
- **Local ASR server (off by default)**: turns the phone into a speech-recognition endpoint other devices can call over the LAN. HTTP `POST /v1/audio/transcriptions` for whole files and a WebSocket at `/v1/audio/stream` for streaming, both behind a Bearer token. The server never opens the microphone; the client sends audio it already captured, and the audio is decoded in memory only. See [Local ASR server](#local-asr-server).
- **Release automation**: tagging `v*` builds and publishes a signed standalone APK via GitHub Actions.

## Architecture

```text
Fcitx5 / Android IME switcher
        ↓
VoiceInputMethodService (lifecycle, UI, InputConnection)
        ├── PcmAudioRecorder (dedicated AudioRecord thread)
        ├── SherpaAsrEngine (Silero VAD + offline sherpa-onnx decode)
        ├── PunctuationProcessor (optional CT-Transformer punctuation)
        ├── TextPostProcessor / TextNormalizer (ITN, punctuation modes, correction rules)
        └── DebugRecorder (optional, app-private audio + transcript log)
                ↓
        sherpa-onnx v1.13.8 + Silero VAD + bundled, imported, or downloaded local model
                ↓
        InputConnection.commitText() per completed speech segment
```

- **Audio**: 16 kHz, mono, signed PCM16. Recording has no fixed length limit; the no-segment fallback decodes only the latest 30 seconds.
- **ASR**: Silero VAD probabilities every 512 samples drive a local endpoint state machine; each completed segment is decoded offline. Segments are committed after pauses (about 700 ms by default), not word by word. Supported families: `SENSE_VOICE`, `PARAFORMER`, `WHISPER`, `FUNASR_NANO`, `QWEN3_ASR`.
- **Network**: speech recognition is 100% on-device. `INTERNET` is used for model downloads the user starts in **Settings → Model Market**, for optional Cloud LLM refinement (off by default; sends recognized text to the endpoint the user configures), and for the optional local ASR server (off by default; accepts inbound requests from other devices). Microphone audio is never uploaded.
- **ABI / Android**: `arm64-v8a` only; `minSdk 28`, `targetSdk 36`.

See [docs/architecture.md](docs/architecture.md) for lifecycle and resource details.

## Model management

The bundled ASR model is the original [FunAudioLLM SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) `2024-07-17` standard CPU INT8 archive, licensed under the [FunASR Model Open Source License Agreement v1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE). The bundled punctuation model is CT-Transformer zh-en INT8.

In **Settings → Model Market** the app offers directly downloadable models:

| Model | Languages | Notes |
|---|---|---|
| SenseVoice Small 2025-09-09 | zh, yue, en, ja, ko | Newer multilingual SenseVoice checkpoint |
| Paraformer zh (2025-10-07) | zh | Smaller Mandarin model |
| Paraformer zh + yue + en | zh, yue, en | Trilingual Mandarin, Cantonese, English |
| Whisper Tiny multilingual | 90+ languages | Small and fast, MIT licensed |
| Whisper Small multilingual | 90+ languages | Higher accuracy, MIT licensed |
| FunASR Nano 2025-12 | zh dialects/accents, en, ja | About 1 GB, includes Qwen3-0.6B tokenizer files |

Each model card shows size, source URL, languages, and license before download. Model files are verified against pinned SHA-256 checksums and stored in app-private storage. Models can be switched or deleted in the same screen. Downloaded and imported models use the same manifest format; see [docs/model-packages.md](docs/model-packages.md) for local ZIP import details.

## Build

Requirements:

- JBR 25.0.2 (the Android bytecode target remains JVM 17)
- Gradle Wrapper 9.5.0, Android Gradle Plugin 9.3.2
- Android SDK platform 36 and Build Tools 36.0.0
- An `arm64-v8a` Android device (API 28+) and ADB

Prepare pinned model inputs (models and tokens are not tracked in Git, and are copied into ignored directories after SHA-256 verification):

```bash
./scripts/prepare-local-asr.sh
./scripts/prepare-local-punctuation.sh
./scripts/prepare-legal-assets.sh
```

Build and test:

```bash
export JAVA_HOME="/path/to/jbr-25.0.2"
export ANDROID_SDK_ROOT="/path/to/Android/Sdk"
export ANDROID_HOME="$ANDROID_SDK_ROOT"

./gradlew --no-daemon test lintDebug assembleDebug assembleRelease
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

Standalone signed release APK with models bundled inside (the same build used by GitHub Releases):

```bash
./gradlew --no-daemon test lintRelease assembleRelease -PbundleModelsInRelease=true
```

Pinned local model hashes (verified by `scripts/prepare-local-asr.sh`):

| Artifact | Pinned version | SHA-256 |
|---|---|---|
| SenseVoice archive | `2024-07-17 INT8` | `7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e` |
| `model.int8.onnx` | `2024-07-17 INT8` | `c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51` |
| `tokens.txt` | `2024-07-17` | `f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc` |
| Silero VAD | `silero_vad.onnx` | `9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6` |

## Install and enable

```bash
adb install -r Voxstroke-0.4.1-arm64-v8a.apk
adb shell ime enable io.github.sterramind.voxstroke/.VoiceInputMethodService
adb shell ime set io.github.sterramind.voxstroke/.VoiceInputMethodService
```

Grant microphone permission, then enable the IME in Android keyboard settings if required. To use the voice button inside Fcitx5: open Fcitx5 Android settings, enable **Show voice input button**, and open a non-password text field.

The voice panel supports tap-to-start/tap-to-stop or hold-to-talk. The top-left keyboard button returns to the previous IME (or opens the IME picker when there is no previous IME); the top-right backspace button deletes the selection or the previous character.

## Settings

Open **Voxstroke** from the launcher. The settings page provides:

- model selection, model import (ZIP), model install/uninstall, and the **Model Market** entry;
- punctuation mode (`smart`, `auto`, `off`), automatic punctuation, and ITN;
- auto-correction switch with editable `from=>to` replacement rules;
- recognition language (auto, Mandarin, Cantonese, English, Japanese, Korean);
- capitalization mode (`as_spoken`, `sentence`, `lowercase`, `uppercase`);
- inference provider (`cpu`, `qnn`, `nnapi`) and thread count;
- VAD sensitivity, endpoint silence, and microphone permission status;
- debug mode switch, save-audio option, and the debug session viewer.

Settings are stored in app-private preferences and applied by rebuilding the recognizer the next time the voice panel opens (no network involved).

## Local ASR server

Off by default. Turning on **Settings → Local ASR server** starts a foreground service that listens on a TCP port (default `8765`) and accepts speech-recognition requests from other devices on the network. The server never opens the microphone: a client sends audio it already captured, and the audio is decoded in memory only, never written to disk.

Requests are authenticated with a Bearer token shown in Settings (copyable, regenerable). The server never starts the microphone, and it does not initiate outbound connections.

### Endpoints

| Method | Path | Auth | Purpose |
|---|---|---|---|
| `GET` | `/health` | no | Liveness probe; returns `{"status":"ok","model":"…","provider":"…"}` |
| `POST` | `/v1/audio/transcriptions` | Bearer | Whole-file transcription |
| `WS` | `/v1/audio/stream` | Bearer | Streaming transcription |

`POST /v1/audio/transcriptions` takes `multipart/form-data` with a `file` part containing 16 kHz mono 16-bit PCM WAV, and replies `200` with `{"text":"…"}`. Errors: `400` malformed or unsupported audio, `401` missing or wrong token, `413` body over the 50 MB limit, `415` unsupported content type, `500` recognizer failure.

`WS /v1/audio/stream` accepts binary frames of 16 kHz mono PCM16 and a final text frame `{"type":"end"}`. The server pushes `{"type":"partial","text":"…"}` after each speech segment and `{"type":"final","text":"…"}` at the end, then closes. A second concurrent stream gets `{"type":"error","code":"busy"}`; audio that is not 16-bit PCM gets `{"type":"error","code":"invalid_audio"}`. Only one streaming session runs at a time, and a single session is capped at 600 seconds of audio.

### Listening address

The server binds `0.0.0.0` by default. When a `tailscale0` interface is up, it binds that interface's address instead, so the service is reachable over the tailnet rather than the whole LAN. Settings shows the effective address.

### Example

```bash
# Health probe (no token needed)
curl http://PHONE:8765/health

# Whole-file transcription
curl -X POST http://PHONE:8765/v1/audio/transcriptions \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@recording.wav"
```

Audio must be 16 kHz mono 16-bit PCM WAV; convert other input with `ffmpeg -i input -ar 16000 -ac 1 -c:a pcm_s16le out.wav`.

## Privacy and network behaviour

- No telemetry, cloud ASR, advertising, or account system exists, and there is no background network access unless the user enables an optional feature.
- `INTERNET` is used for user-initiated model market downloads, optional Cloud LLM refinement, and the optional local ASR server. Microphone audio is never uploaded.
- **Cloud LLM refinement** (off by default): when enabled in Settings with a base URL and model name, Voxstroke POSTs the recognized text to the OpenAI-compatible endpoint the user configured, together with the API key if provided. The endpoint operator's privacy terms apply to that text. No audio is sent.
- **Local ASR server** (off by default): listens on a TCP port and accepts authenticated inbound recognition requests from other devices; audio is decoded in memory and never written to disk. See [the local ASR server section](#local-asr-server) above.
- Audio stays in bounded in-memory VAD and 30-second fallback buffers and is discarded after recognition, unless the user enables debug recording.
- Debug recordings are stored only in app-private storage (`filesDir/debug_recordings/`), off by default, and are never uploaded automatically.
- Without refinement or the local ASR server enabled, recognized text is committed only to the active Android `InputConnection`.

More details: [PRIVACY.md](PRIVACY.md) and [app/src/main/assets/legal/privacy_policy.txt](app/src/main/assets/legal/privacy_policy.txt).

## Known limitations

- The APK is large because it embeds the ASR model (about 238 MB) plus the punctuation model.
- SenseVoice is a segmented offline model: there are no word-by-word partial results or composing text. Incremental commits happen only after VAD detects a speech endpoint (default silence about 700 ms; configuring shorter endpoint silence reduces latency).
- VAD minimum speech (about 256 ms), pre-roll (about 224 ms), and maximum segment (15 seconds) are fixed. If VAD produces no segment, explicit stop falls back to decoding the full recording once.
- Standard ONNX models cannot use QNN in this APK: QNN needs a precompiled context binary and QNN system libraries (`libQnnHtp.so`, `libQnnSystem.so`) that are not present in the AAR, so the app falls back to CPU. NNAPI is available but measured slower than CPU on a OnePlus 13 (CPU ~155–166 ms vs NNAPI ~369 ms for the same 5.6 s clip). There is no GPU provider.
- Debug recording is a troubleshooting tool; it records session audio and recognition text locally when explicitly enabled.
- Only `arm64-v8a` is packaged.

## Release workflow

Pushing a tag matching `v*` (or manually running the `Release` workflow) runs tests, lint, and `assembleRelease -PbundleModelsInRelease=true` with GitHub Secrets for signing, then publishes the APK to GitHub Releases. See [.github/workflows/release.yml](.github/workflows/release.yml) and [docs/release-checklist.md](docs/release-checklist.md).

## License and upstream attribution

Voxstroke is a fork and derivative work of [**Fcitx5 SenseVoice**](https://github.com/stormrise/fcitx5-sensevoice) (Copyright 2026 stormrise, licensed under Apache-2.0). It adds model market downloads, model import, punctuation restoration, post-processing modes, debug recording, and renames the application package to `io.github.sterramind.voxstroke`.

Original source and documentation are licensed under the [Apache License 2.0](LICENSE), copyright 2026 stormrise. All original copyright notices, [NOTICE](NOTICE), and third-party attributions for `sherpa-onnx`, ONNX Runtime, Silero VAD, and bundled speech models are preserved in full. Third-party runtimes and models are not relicensed; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

The launcher icon uses original vector artwork. Product names and marks belong to their respective owners; Apache-2.0 grants no trademark rights.

## Project policies

- [Contributing](CONTRIBUTING.md)
- [Privacy](PRIVACY.md)
- [Security reporting](SECURITY.md)
- [Release checklist](docs/release-checklist.md)
- [Changelog](CHANGELOG.md)
- [Model packages](docs/model-packages.md)
