# Privacy

Voxstroke performs speech recognition locally on the Android device by default. If the user turns on the optional remote speech service (off by default), recognition is delegated to the speech service endpoint the user configured and no local ASR model is loaded; audio is then uploaded to that endpoint.

## Data handled by the app

- The app requests microphone access only while the user starts voice input.
- Audio is held in bounded memory for VAD and recognition. The app does not save recordings.
- Recognized text is sent only to the currently active Android `InputConnection`, which belongs to the app and field selected by the user.
- Diagnostic logs contain operational metadata such as durations, sample counts, result lengths, and errors. They do not contain raw PCM or complete transcripts.
- Model packages the user selects in the Model Market are downloaded to app-private storage together with their manifest metadata (license and source URL), as are packages imported by the user.
- Cloud LLM refinement (off by default): when the user turns it on and sets an endpoint, the recognized text is sent to that endpoint for rewriting. Audio is not sent.
- Remote speech service (off by default): when the user turns it on, the app shows a warning that captured audio will be sent to the configured service endpoint before the switch takes effect. With the service enabled, the app loads no local ASR model and performs no on-device ASR inference; the audio captured for a recognition request is encoded as WAV and uploaded to the endpoint the user configured. The remote service performs recognition and applies its own punctuation and replacement rules; the returned text is inserted as-is. Audio stays in memory and is never written to storage.
- Local ASR server (off by default): when the user enables **Settings → Local ASR server**, a foreground service listens on a TCP port and accepts audio from other devices or apps. The server never starts the microphone; the client sends audio it already captured. Requests are authenticated with a per-installation token the user can view, copy, and regenerate. Audio is decoded in memory and never written to storage. The listening address is shown in Settings, and a Tailscale interface, when present, is preferred so the server is not exposed to the whole local network. Turning the switch off or using the notification's stop action stops the service.

## Collection and sharing

The app contains no analytics, advertising, telemetry, or account system, and every cloud feature is off by default: remote speech service recognition, cloud LLM refinement, and the local ASR server all stay inactive until the user turns them on. The project operator therefore does not collect or share personal data through the app. The `INTERNET` permission is used for user-initiated model downloads, for the optional local ASR server to accept inbound connections, and, if the remote speech service or Cloud LLM refinement is turned on, to send the user's data to the endpoints the user configured (audio for the former, recognized text for the latter).

The destination app, Android system services, keyboard framework, and device vendor operate under their own privacy terms. This document describes only Voxstroke itself.

Changes that add networking, persistent audio/transcript storage, telemetry, or new sensitive permissions require this document and the implementation to be reviewed before release.

## Contact

- Project home: https://github.com/sterraMind/voxstroke
- Security issues: https://github.com/sterraMind/voxstroke/security/advisories/new
