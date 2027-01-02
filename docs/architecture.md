# Architecture

## Boundary

`voxstroke` is an independent Android Voice IME. Its only integration contract with Fcitx5 is the standard Android input-method registration and a subtype whose mode is `voice`.

## Threads

| Thread | Responsibilities |
|---|---|
| Android main | IME lifecycle, touch handling, status rendering, permission launch, `InputConnection` access |
| `voxstroke-audio` | `AudioRecord` creation, blocking reads, stop, release |
| `voxstroke-asr` | model install/verification, Silero VAD JNI, synchronous SenseVoice decode, native resource release |

The main thread never reads microphone PCM or calls sherpa-onnx decode.

## Recording and recognition

```text
tap/hold microphone
  → AudioRecord (16 kHz / mono / PCM16)
  → ordered PCM tasks on the single ASR executor
  → PCM16 normalized to float [-1, 1)
  → Silero probability per 512-sample frame
  → tested Kotlin endpoint state machine
  → speech endpoint after configured silence (about 700 ms by default, or stop + flush)
  → one OfflineStream per completed speech segment
  → SherpaAsrEngine.decode() (SenseVoice, Paraformer, Whisper, FunASR Nano, or Qwen3-ASR)
  → optional PunctuationProcessor (CT-Transformer)
  → TextPostProcessor / TextNormalizer (ITN and auto-correction rules)
  → commit non-empty segment and continue recording
```

Silero probability inference is streaming, but SenseVoice is not. The local state machine requires about 256 ms of speech probability, preserves about 224 ms of pre-roll, and closes a segment after the configured silence duration (about 704 ms by default) below the negative threshold. No transcript is emitted until a segment completes; this is pause-delimited incremental recognition rather than word-by-word partial recognition. Each completed segment owns one sherpa offline stream, released in `finally`. If VAD produces no segment, explicit stop falls back to decoding the bounded full recording once. VAD and recognizer live for the IME service lifetime and are explicitly released during destruction.

The audio thread only reads PCM and enqueues work. Every VAD and recognizer JNI call is serialized on `voxstroke-asr`. On explicit stop, `finish()` is queued after all PCM tasks and flushes an in-progress VAD segment. Cancel and focus loss instead queue a reset and invalidate the recording generation, so already-decoded background results cannot reach a new input target.

## Input-session safety

Recognition captures the current input-session number and recording generation before capture starts. A non-empty segment is committed only if:

- the input view is still active;
- the input-session number is unchanged;
- the recording generation is unchanged (not cancelled, replaced, or failed);
- `currentInputConnection` is non-null;
- `commitText()` returns success.

Otherwise the result is discarded and a reason is logged without logging the transcript.

## Model lifecycle

The first initialization copies the bundled SenseVoice model, tokens, and Silero VAD model into an app-private staging directory, verifies fixed SHA-256 values, renames the staging directory atomically, and marks the installed files read-only. Later initializations verify all files before use. Corrupt, missing, or unverified files cannot reach sherpa-onnx.

Users can import additional local model ZIP packages from Settings. `ModelManager` validates `manifest.json` (model family, required file roles, relative paths, license, source URL, and optional SHA-256 values), copies the archive into app-private storage with a size limit, verifies checksums, and records the imported model in the catalog. Imported model checksums are verified again on every load. A custom model id that conflicts with a bundled model is rejected.

Downloadable Model Market entries are not hardcoded in the APK. The list comes from a remote catalog document (`catalog/models.json` in this repository by default; the URL can be overridden in Settings to point at a self-hosted mirror). The catalog is fetched only when the Market screen is opened or manually refreshed, is cached in app-private storage (`files/model_market/`) together with the fetch time and source URL, and is shown from cache first while a background refresh runs. A catalog document that fails validation is rejected as a whole and the cache keeps serving; individual invalid entries are dropped. Downloading a listed model remains a user-initiated action.

`PunctuationProcessor` loads the bundled CT-Transformer punctuation model and runs only when the user enables punctuation. `TextPostProcessor` applies inverse text normalization and auto-correction; `TextNormalizer` handles user-defined `from=>to` rules, spacing, punctuation cleanup, and duplicate punctuation.

Recognition language, selected model, punctuation, auto-correction rules, inverse text normalization, VAD threshold preset, and endpoint silence are stored in app-private `SharedPreferences`. `onStartInputView()` compares the stored settings with the loaded engine configuration. A change queues a replacement recognizer on the single ASR executor; an initialization generation prevents an older, slower initialization from replacing a newer configuration. The previous native engine is released only after its replacement is ready.

## Local ASR server

`AsrServerService` is a foreground service (`foregroundServiceType="specialUse"`) that is off unless the user enables it in Settings. It hosts `AsrHttpServer`, a Ktor CIO server, and implements `AsrServerBackend` so the HTTP layer stays free of Android types and can be unit-tested against a fake recognizer.

```text
client (LAN / tailnet)
  → Ktor CIO, Bearer token checked before route resolution
  ├── GET  /health                  no auth, liveness only
  ├── POST /v1/audio/transcriptions multipart WAV → PcmWav.parse → decode
  └── WS   /v1/audio/stream         binary PCM16 frames, {"type":"end"} to finish
  → AsrServerService backend
  → AsrEngineHost (shared RecognizerCache, capacity 2)
  → SherpaAsrEngine on the single "asr-server" executor thread
```

Decoding is serialized: one decode task at a time, shared by HTTP transcriptions and WebSocket streams, because sherpa-onnx offline streams are not safe to run concurrently on one engine. The service never opens the microphone; the client supplies audio it already captured.

`AsrEngineHost` owns the `RecognizerCache` so the IME and the server share one pool of at most two engines instead of each building their own. `EngineResidency.holdsOwner()` lets the server tell whether the IME still needs an engine before evicting it. The server follows the model-residency setting: with a non-resident setting the engine is released after the idle timeout and reloaded on the next request; with `RESIDENT` it is released when the service stops.

`PcmWav` parses 16-bit PCM WAV, picks the first channel when the file is stereo, and resamples to 16 kHz by linear interpolation. It rejects files that are not RIFF/WAVE, not PCM, or not 16-bit.

Only one WebSocket session runs at a time; a second connection receives `{"type":"error","code":"busy"}` and is closed. A session is capped at 600 seconds of audio plus a 60-second wall-clock grace, so a client that connects and sends nothing cannot hold the decoder forever.

## Offline and privacy properties

- `INTERNET` permission is declared for downloading user-selected models in the Model Market (`ModelDownloadManager`), for fetching the Model Market catalog document when the Market screen is opened or refreshed, for the optional local ASR server to accept inbound connections, for Cloud LLM refinement, which sends recognized text to the user-configured endpoint when the feature is on, and for the optional remote speech service, which uploads captured audio as WAV to the user-configured transcription endpoint when the feature is on. Audio leaves the device only when the user turns on the remote speech service.
- Speech recognition runs on-device via sherpa-onnx by default; when the user enables the remote speech service, the input method loads no local ASR model, performs no on-device ASR inference (local VAD segmentation is also skipped because its model ships inside the ASR model package), and delegates recognition to the configured endpoint. There is no automatic fallback between the two paths.
- Audio is bounded in memory; it is not written to shared or private storage. The local ASR server decodes uploaded audio in memory and discards it.
- The local ASR server is off by default, requires a Bearer token, and binds a Tailscale interface address in preference to `0.0.0.0` when one is present.
- Logs contain durations, sample counts, result lengths, and error diagnostics, never raw PCM or complete transcript text.
