# Privacy

Voxstroke performs speech recognition locally on the Android device.

## Data handled by the app

- The app requests microphone access only while the user starts voice input.
- Audio is held in bounded memory for VAD and recognition. The app does not save or upload recordings.
- Recognized text is committed to the currently active Android `InputConnection`, which belongs to the app and field selected by the user. If optional Cloud LLM refinement is enabled, recognized text is also POSTed to the OpenAI-compatible endpoint configured by the user (see below).
- Diagnostic logs contain operational metadata such as durations, sample counts, result lengths, and errors. They do not contain raw PCM or complete transcripts.
- A model package imported by the user is stored in app-private storage together with its manifest metadata (license and source URL). The app does not upload or download model packages.
- Cloud LLM refinement (off by default): when enabled in **Settings** with a base URL and model name, recognized text is POSTed to the OpenAI-compatible endpoint the user configured, along with the API key if provided. No audio is sent. The endpoint operator's own privacy terms govern what happens to that text.
- Local ASR server (off by default): when the user enables **Settings → Local ASR server**, a foreground service listens on a TCP port and accepts audio from other devices or apps. The server never starts the microphone; the client sends audio it already captured. Requests are authenticated with a per-installation token the user can view, copy, and regenerate. Audio is decoded in memory and never written to storage. The listening address is shown in Settings, and a Tailscale interface, when present, is preferred so the server is not exposed to the whole local network. Turning the switch off or using the notification's stop action stops the service.

## Collection and sharing

The app contains no analytics, advertising, telemetry, account system, or cloud ASR. The project operator does not collect or share personal data through the app. `INTERNET` is used for user-initiated model downloads and, only when enabled by the user, for Cloud LLM refinement and the local ASR server. Microphone audio is never uploaded.

The destination app, Android system services, keyboard framework, and device vendor operate under their own privacy terms. This document describes only Voxstroke itself.

Changes that add networking, persistent audio/transcript storage, telemetry, or new sensitive permissions require this document and the implementation to be reviewed before release.

## Contact

- Project home: https://github.com/sterraMind/voxstroke
- Security issues: https://github.com/sterraMind/voxstroke/security/advisories/new
