# User-imported model packages

Fcitx5 Voice keeps its bundled SenseVoice and punctuation models, offers downloadable models in **Settings → Model Market** (`INTERNET` is used only to fetch the model files the user chooses), and also accepts a local ZIP package from **Settings → 识别模型 → 导入模型包（ZIP）** for fully offline sideloading.

## Package layout

The ZIP root must contain `manifest.json` and every file named in its `files` object:

```text
my-sensevoice.zip
├── manifest.json
├── model.int8.onnx
├── tokens.txt
└── silero_vad.onnx
```

The app validates the manifest, rejects absolute paths and `..`, checks declared SHA-256 values, and copies the package into app-private storage. A package whose `id` matches a bundled model is rejected.

## `manifest.json`

```json
{
  "id": "my-sensevoice-en-int8",
  "displayName": "My SenseVoice English INT8",
  "family": "SENSE_VOICE",
  "languages": "en",
  "description": "Local model imported by the user",
  "license": "Apache-2.0",
  "sourceUrl": "https://example.com/my-model",
  "files": {
    "model": "model.int8.onnx",
    "tokens": "tokens.txt",
    "vad": "silero_vad.onnx"
  },
  "checksums": {
    "model": "64-character SHA-256 hex digest",
    "tokens": "<SHA-256 of tokens.txt>",
    "vad": "64-character SHA-256 hex digest"
  }
}
```

| Field | Required | Notes |
|---|---|---|
| `id` | yes | Lowercase letters, digits, `.`, `_`, `-`; maximum 64 characters; must not equal a bundled model id. |
| `displayName` | no | Shown in the model selector; falls back to `id`. |
| `family` | yes | One of `SENSE_VOICE`, `PARAFORMER`, `WHISPER`, `FUNASR_NANO`, `QWEN3_ASR`. |
| `languages` | no | Informational language list shown in the model card. |
| `description` | no | Informational description. |
| `license` | yes | License identifier or short statement. |
| `sourceUrl` | yes | URL of the model source or model card. |
| `files` | yes | Map from sherpa-onnx file role to a relative path inside the ZIP. |
| `checksums` | recommended | Map from file role to SHA-256. When present, the app verifies it during import and again when loading the model. |

### Required file roles

| Family | Required `files` keys |
|---|---|
| `SENSE_VOICE` | `model`, `tokens`, `vad` |
| `PARAFORMER` | `model`, `tokens`, `vad` |
| `WHISPER` | `encoder`, `decoder`, `tokens`, `vad` |
| `FUNASR_NANO` | `encoderAdaptor`, `llm`, `embedding`, `tokenizer`, `vad` |
| `QWEN3_ASR` | `convFrontend`, `encoder`, `decoder`, `tokenizer`, `vad` |

`vad` must point to the Silero VAD ONNX file used by the app. `tokenizer` for `FUNASR_NANO` and `QWEN3_ASR` is the tokenizer file expected by the corresponding sherpa-onnx model family. The app currently runs inference on CPU with one thread and greedy decoding; it does not download missing files.

## Build the ZIP

Put the model files and `manifest.json` in one directory, then run:

```bash
python scripts/package-model.py /path/to/my-sensevoice -o my-sensevoice.zip
```

The helper reads `manifest.json`, verifies the required fields and files, computes missing SHA-256 values, rejects path traversal, and writes a stored (uncompressed) ZIP. If you prefer another ZIP tool, keep `manifest.json` at the ZIP root and use forward-slash relative paths.

## Hash verification

This project verifies model file integrity with SHA-256 in two places.

- **Source of truth.** For bundled models, the expected digests live in `app/src/main/java/org/fcitx/fcitx5/android/voice/ModelCatalog.kt` (`CatalogModel.checksums` and `BundledModels`). For models downloaded from the in-app market, the expected digests live next to each file entry in `app/src/main/java/org/fcitx/fcitx5/android/voice/ModelMarketCatalog.kt` (`MarketFile.sha256`) and were recorded from the upstream release file metadata (Hugging Face / release asset) before being committed.
- **When the app checks.** `ModelManager` verifies the bundled model files when they are copied out of the APK assets, and verifies imported / downloaded model files when a model is installed and again when it is resolved for loading. A model whose digest does not match is not loaded.

To recheck a file by hand on Windows, run:

```powershell
certutil -hashfile <file> SHA256
```

Compare the printed digest with the value recorded in `ModelCatalog.kt` or `ModelMarketCatalog.kt` for that file. The values must match exactly (hex, case does not matter).

## Install and select

1. Copy the ZIP to the phone.
2. Open **Fcitx5 Voice** and scroll to **识别模型**.
3. Tap **导入模型包（ZIP）** and choose the ZIP.
4. Select the imported model in the model dropdown.
5. Open a text field; the voice panel rebuilds the recognizer with the selected model. The punctuation model and auto-correction settings remain controlled by the switches on the same card.

Only import model files you are allowed to use. The package license and source URL are stored with the model, and the app does not remove the original model's license obligations.
