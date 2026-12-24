# Third-party notices

The Apache License 2.0 in [`LICENSE`](LICENSE) covers this repository's original source and documentation. It does **not** relicense third-party runtimes, models, model weights, names, or marks.

The model files below are downloaded by `scripts/prepare-local-asr.sh` and `scripts/prepare-local-punctuation.sh` into ignored paths. The sherpa-onnx Android AAR is resolved by Gradle from JitPack (`com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8`), which republishes the official GitHub release AAR. These binaries are not part of the Git source distribution.

## Dependency summary

| Component | Pinned artifact | License | Notes |
|---|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx/tree/v1.13.8) | Android AAR `v1.13.8` | Apache-2.0 | The upstream AAR does not contain a `LICENSE` or `NOTICE` entry. Preserve the Apache-2.0 license when redistributing it. |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime/tree/v1.27.1) | `1.27.1`, inside the sherpa-onnx AAR | MIT | The version is fixed by sherpa-onnx's tagged Android build and is also present in the native binary. Binary redistribution must include ONNX Runtime's `LICENSE` and its exact [`ThirdPartyNotices.txt`](https://github.com/microsoft/onnxruntime/blob/v1.27.1/ThirdPartyNotices.txt). |
| [Silero VAD](https://github.com/snakers4/silero-vad) | `silero_vad.onnx` | MIT | Copyright © 2020-present Silero Team. |
| [SenseVoice source](https://github.com/FunAudioLLM/SenseVoice) | Upstream source only | MIT | Copyright © 2025 FunASR. The source-code license does not determine the model-weight license. |
| [SenseVoiceSmall weights and tokens](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) | sherpa-onnx conversion dated `2024-07-17` | FunASR Model Open Source License Agreement v1.1 | Original multilingual checkpoint by FunAudioLLM / Alibaba Group. License sections 2.1-2.2 allow free use, copying, modification, and sharing with attribution and model-name retention. |
| Punctuation model | CT-Transformer zh-en vocab272727 INT8, `2024-04-12` | Apache-2.0 on the source model card | Converted from `iic/punc_ct-transformer_zh-cn-common-vocab272727-pytorch` and distributed in the sherpa-onnx punctuation-models release. |
| User-imported models | User-provided ZIP | Model-specific | The app stores the manifest's `license` and `sourceUrl` with each imported model. Users and distributors are responsible for complying with the imported model's license. |

Exact model URLs and SHA-256 values are recorded in the preparation script and in [`README.md`](README.md).

## SenseVoiceSmall model weights

The bundled model is the original multilingual FunAudioLLM SenseVoiceSmall checkpoint converted by sherpa-onnx:

```text
sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2
SHA-256: 7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e
```

- Source model card: <https://huggingface.co/FunAudioLLM/SenseVoiceSmall>
- Author: FunAudioLLM / Alibaba Group (<https://github.com/FunAudioLLM/SenseVoice>)
- Model name retained: `SenseVoiceSmall`
- License: [FunASR Model Open Source License Agreement v1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE)

Under sections 2.1 and 2.2 of that agreement, users may freely use, copy, modify, and share the model weights provided they attribute the source and author and retain the model name (`SenseVoiceSmall`). Section 3 is a liability disclaimer. The full bilingual license text is bundled in `app/src/main/assets/legal/third_party_notices.txt` and inside the app. Model files remain ignored by Git and are downloaded by the preparation script into builds.

## Punctuation model

The bundled punctuation model is:

```text
sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8.tar.bz2
```

Its source model card is `iic/punc_ct-transformer_zh-cn-common-vocab272727-pytorch`, marked Apache-2.0. The converted artifact is distributed by the sherpa-onnx punctuation-models release. The exact SHA-256 and attribution are recorded in `app/src/main/assets/legal/model_attribution.txt` and `docs/model-packages.md`.

## MIT license — ONNX Runtime

```text
MIT License

Copyright (c) Microsoft Corporation

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## MIT license — Silero VAD

```text
MIT License

Copyright (c) 2020-present Silero Team

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Names, marks, and artwork

This is an unofficial, independent Android Voice IME. It is not an Fcitx addon and is not affiliated with the Fcitx, SenseVoice, FunASR, Google, Android, Linux, or Tux projects or their owners. Apache-2.0 grants no trademark rights.

The launcher foreground is an original penguin-inspired vector drawn for this project; no upstream Fcitx, Tux, Google Voice Input, or Typeless artwork is embedded. References to other products describe interoperability or design comparison only.
