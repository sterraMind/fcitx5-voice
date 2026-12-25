# Manual device acceptance

Run these checks on an authorized `arm64-v8a` Android device before distributing a binary. Keep results per Android and device-software version.

## Prerequisite

Connect and authorize the device, then confirm it is visible:

```bash
adb devices -l
```

The output must contain one device whose state is `device`, not `unauthorized` or `offline`.

## Phase 1 installation and IME registration

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime list -a
```

Expected component:

```text
org.fcitx.fcitx5.android.voice/.VoiceInputMethodService
```

Enable the IME from Android's keyboard/input-method settings. Do not replace the user's default input method through ADB without explicit confirmation.

## Phase 2 Fcitx5 discovery

1. Open Fcitx5 Android settings.
2. Enable **显示语音输入按钮**.
3. If the version exposes a preferred voice-input selector, choose **Fcitx5 Voice**.
4. Open a normal, non-password text field.
5. Confirm Fcitx5 shows the voice-input button.
6. Tap it and confirm Android switches to **Fcitx5 Voice**.

Capture diagnostics if discovery or switching fails:

```bash
adb shell ime list -a
adb shell dumpsys input_method > /tmp/fcitx5-sensevoice-input-method.txt
adb logcat -d -v threadtime > /tmp/fcitx5-sensevoice-logcat.txt
```

Do not continue to microphone or ASR implementation if this integration check fails.

## Settings

1. Open **Fcitx5 Voice** from the Android launcher.
2. Confirm the **识别模型** section lists the bundled SenseVoice model and offers **导入模型包（ZIP）**.
3. Confirm automatic punctuation and auto-correction switches are present and persist after leaving and reopening the page.
4. Enter a custom rule such as `测试=>测试通过`, leave the page, and confirm the rule remains after reopening.
5. Confirm language offers automatic, Mandarin, Cantonese, English, Japanese, and Korean.
6. Select **Automatic**, disable smart formatting, choose a different sensitivity and endpoint silence, then leave the page.
7. Reopen the page and confirm all values persisted.
8. Return to a text field, open the voice panel, and confirm logcat reports `MODEL_INIT_SUCCESS` with the selected settings.
9. Restore defaults and confirm the next voice-panel initialization reports the default language, ITN, threshold `0.25`, and endpoint silence `0.7`.
10. Confirm the microphone section shows the current permission state and can launch the system permission request when access is missing.

### Imported model check

1. Build a ZIP with `scripts/package-model.py` or another ZIP tool, using `manifest.json` from `docs/model-packages.md`.
2. Tap **导入模型包（ZIP）**, choose the ZIP, and confirm the model appears in the selector.
3. Select the imported model, open a text field, and confirm the voice panel initializes it without crashing.
4. Remove the imported model and confirm the selector falls back to the bundled model.
5. Try importing a ZIP with a wrong checksum and confirm the app reports an error and does not install it.

### Model market download check

1. Open **Model market** from Settings and confirm each card shows source, size, and license before download.
2. Tap **Download and install** on a large model (FunASR Nano) and confirm the confirmation dialog uses the same rounded Material 3 style as the rest of the app.
3. While downloading, tap **Cancel** once. Confirm the card returns to **Download and install** within one second, the partial `.part` file keeps its size, and the ongoing "Downloading model" notification disappears.
4. Tap **Download and install** again. Confirm the progress continues from the previous percentage (not from 0) and files that already finished are not downloaded again.
5. Start the download, turn the screen off, and leave the device untouched for at least 8 minutes (on MIUI/HyperOS, also test with the app's battery saver policy left at the default). Wake the device and confirm the model finished installing while the screen was off and no "Unable to resolve host" error is shown. Evidence to collect: `adb shell dumpsys activity services org.fcitx.fcitx5.android.voice` (service `isForeground=true` during the transfer) and `adb logcat -s FCITX5-SENSEVOICE` (no `MODEL_DOWNLOAD_FAILED`).
6. Turn airplane mode on, tap **Download and install**, and confirm the card shows a download failure once (after automatic retries) and the installed models remain usable; turn airplane mode off and tap retry to resume.
7. Fill the storage below the model size (debug environment) and confirm the download is refused with the required and free space shown, and no network request starts.

### Punctuation and auto-correction check

1. Enable punctuation and auto-correction, open a text field, and dictate a short Chinese sentence with a pause.
2. Confirm the committed text contains punctuation.
3. Add a rule that maps a phrase you can dictate reliably, dictate that phrase, and confirm the rule is applied.
4. Disable auto-correction, repeat the same phrase, and confirm the rule is no longer applied.

## Voice UI and recognition

1. Switch from Fcitx5 to Fcitx5 Voice using the Fcitx5 voice button.
2. Confirm the Voice IME window has the same visible height as Fcitx5 and has balanced top/bottom spacing.
3. Tap the center microphone, speak one Chinese phrase, pause for about one second, then speak another phrase. Confirm the first phrase is inserted during the pause, recording remains active, and the second phrase is inserted after the next pause.
    While speaking, confirm the three mirrored waveform bars follow the live microphone level: louder speech produces taller peaks, silence falls back toward the minimum, and stopping recording resets the waveform.
4. Tap again to stop. If speech is still in progress without enough trailing silence, confirm the final segment is flushed and inserted once.
5. Hold the microphone, speak, and release. Confirm the final segment is flushed and inserted once.
6. Tap the top-right backspace icon. Confirm the selection or previous character is deleted.
7. Hold the top-right backspace icon. Confirm deletion begins after the long-press threshold, proceeds at a controllable pace (about 10 characters per second), and stops immediately when the finger is released.
8. Tap the top-left keyboard icon. Confirm Android returns to the IME that opened the Voice IME. If the Voice IME was selected through ADB and no history exists, confirm the system IME picker opens.

## Failure paths

- Revoke microphone permission, tap the microphone, and confirm the permission Activity appears without a crash.
- Deny permission and confirm a readable permission-required state remains.
- Start recording and switch applications/input fields. Confirm recording stops and no transcript is committed to the new field.
- Start speaking, cancel the hold gesture before the VAD segment is committed, and confirm no delayed segment appears.
- Corrupt or remove the installed private model in a debug environment, restart the IME, and confirm `MODEL_INIT_FAILED` plus a readable model error. Restore by reinstalling/clearing app data afterward.
- Record silence and confirm no empty text is committed.

## Offline test

This is a manual acceptance step because wireless ADB depends on Wi-Fi:

1. Enable airplane mode.
2. Disable Wi-Fi and mobile data.
3. Open a local text field.
4. Use Fcitx5 to open Fcitx5 Voice.
5. Record a Chinese phrase and confirm it is committed.

The APK declares `INTERNET` only for downloading models from the Model Market; offline recognition with an already-installed model must work in airplane mode. Verify declared permissions:

```bash
$ANDROID_HOME/build-tools/36.0.0/aapt2 dump permissions \
  app/build/outputs/apk/debug/app-debug.apk
```

Expected permissions include `android.permission.RECORD_AUDIO` and `android.permission.INTERNET`.

## Multi-application matrix

Record PASS/FAIL separately for:

- an OEM notes application
- a Chromium-based browser address/text field
- a messaging application
- a terminal or plain-text editor
- a standard Android `EditText` test application

For each application, test tap-to-toggle, hold-to-record, backspace, return-to-previous-IME, empty audio, and focus loss.
