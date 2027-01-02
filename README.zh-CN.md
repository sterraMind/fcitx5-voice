# Voxstroke

[English](README.md) | [简体中文](README.zh-CN.md)

基于 [Fcitx5 SenseVoice](https://github.com/stormrise/fcitx5-sensevoice) 派生的 Android 纯离线语音输入法，本仓库地址：**[sterraMind/voxstroke](https://github.com/sterraMind/voxstroke)**。项目原名 Fcitx5 Voice，2026-12-29 更名为 Voxstroke。

当前版本：**0.4.1**（versionCode 12）。请从 [GitHub Releases](https://github.com/sterraMind/voxstroke/releases/latest) 下载已签名的独立 APK；安装包已内置 ASR 与标点模型，首次启动无需联网下载。仅支持 Android 9（API 28）及以上的 `arm64-v8a` 设备。

> [!IMPORTANT]
> 本项目是非官方项目，与 Fcitx、SenseVoice、FunASR、Google、Android 及其所有者无隶属或关联关系。仓库原创源码使用 Apache-2.0 许可证；内置或下载的模型权重与原生运行时仍受各自条款约束，详见文末「许可证与上游归属」。

![语音输入面板](docs/screenshots/sensevoice-ime-panel.png)

## 本分支新增内容

与上游 Fcitx5 SenseVoice 相比，本仓库增加了：

- **内置原始 SenseVoiceSmall**：改用 `2024-07-17` 多语言 INT8 权重（中、粤、英、日、韩），解决粤语微调权重英文全大写的问题，并改善中英混说效果；标点使用 CT-Transformer zh-en INT8 模型。
- **模型市场**：可在应用内直接下载模型，支持 SHA-256 校验、断点续传、一键取消、自动重试、存储空间检查与 Material 3 确认对话框。可下载模型清单来自远程目录（默认托管于本仓库 `catalog/models.json`，支持远程更新与本地缓存，也可在设置里改用自建镜像），同时保留本地 ZIP 模型包导入。
- **硬件加速选项**：提供 CPU、QNN、NNAPI 三种推理提供方，不可用时自动回退 CPU。普通 ONNX 模型默认走 CPU；QNN 需要预编译的上下文二进制与 QNN 系统库；NNAPI 可用，但在本机基准测试中比 CPU 慢（见「已知限制」）。
- **文本后处理模式**：标点模式（`smart`、`auto`、`off`）、大小写模式（`as_spoken`、`sentence`、`lowercase`、`uppercase`）、ITN 与自定义 `from=>to` 自动纠错规则。
- **调试记录（默认关闭）**：可选记录本次识别的音频、原始识别文本与最终文本，仅保存在应用私有目录，并可在应用内查看、分享或删除；不会上传。
- **本地 ASR 服务（默认关闭）**：把手机变成一个语音识别端点，局域网内其他设备可以通过 HTTP `POST /v1/audio/transcriptions` 提交整段音频，或通过 WebSocket `/v1/audio/stream` 流式提交，两者都要带 Bearer token。服务不会打开麦克风，客户端发送的是自己已经录好的音频，音频只在内存中解码。详见[本地 ASR 服务](#本地-asr-服务)。
- **自动发布**：推送 `v*` 标签后由 GitHub Actions 构建并发布已签名的独立 APK。

## 架构

```text
Fcitx5 / Android 输入法切换器
        ↓
VoiceInputMethodService（生命周期、界面、InputConnection）
        ├── PcmAudioRecorder（独立 AudioRecord 线程）
        ├── SherpaAsrEngine（Silero VAD + 离线 sherpa-onnx 解码）
        ├── PunctuationProcessor（可选 CT-Transformer 标点）
        ├── TextPostProcessor / TextNormalizer（ITN、标点模式、纠错规则）
        └── DebugRecorder（可选，应用私有目录保存音频与识别记录）
                ↓
        sherpa-onnx v1.13.8 + Silero VAD + 内置、导入或下载的本地模型
                ↓
        每个完整语音片段通过 InputConnection.commitText() 提交
```

- **音频**：16 kHz、单声道、有符号 PCM16；录音无固定时长上限，无语音片段时回退识别只处理最近 30 秒。
- **识别**：每 512 个采样点计算一次 Silero VAD 概率，由本地端点状态机切分语音，再对每个完整片段执行离线解码。按停顿分段提交（默认约 700 ms 静音），不是逐字流式输出。支持 `SENSE_VOICE`、`PARAFORMER`、`WHISPER`、`FUNASR_NANO`、`QWEN3_ASR` 模型族。
- **网络**：语音识别默认在设备本地完成；`INTERNET` 权限用于用户在「设置 → 模型市场」中主动发起的模型下载与模型目录获取、可选的「云端大模型润色」——开启后会把识别文本发送到你自己配置的接口地址——以及可选的「远程语音服务」——开启前会弹出云端传输警告，确认后把录音以 WAV 上传到你配置的 OpenAI 兼容转写接口，返回文本原样上屏。远程语音服务关闭（默认）时音频不会上传。
- **ABI / Android**：仅 `arm64-v8a`；`minSdk 28`，`targetSdk 36`。

生命周期和资源管理详见 [docs/architecture.md](docs/architecture.md)。

## 模型管理

内置 ASR 模型为原始 [FunAudioLLM SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) `2024-07-17` 标准 CPU INT8 归档，许可证为 [FunASR 模型开源协议 v1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE)。内置标点模型为 CT-Transformer zh-en INT8。

在**设置 → 模型市场**中可以直接下载（清单来自远程目录，会随目录版本更新；首次打开需要网络获取，之后优先显示本地缓存）：

| 模型 | 语言 | 说明 |
|---|---|---|
| SenseVoice Small 2025-09-09 | 中、粤、英、日、韩 | 新版多语言 SenseVoice 权重 |
| Paraformer 中文（2025-10-07） | 中 | 体积较小的普通话模型 |
| Paraformer 中 + 粤 + 英 | 中、粤、英 | 三语普通话、粤语、英语 |
| Whisper Tiny 多语种 | 90+ 种语言 | 体积小、速度快，MIT 许可 |
| Whisper Small 多语种 | 90+ 种语言 | 精度更高，MIT 许可 |
| FunASR Nano 2025-12 | 中文（7 种方言、26 种口音）、英、日 | 约 1 GB，含 Qwen3-0.6B 分词文件 |

下载前卡片会显示大小、来源链接、语言与许可证；下载文件按固定 SHA-256 校验并保存在应用私有存储中，可在同一页面切换或删除。下载模型与本地导入模型使用同一套清单格式，本地 ZIP 导入说明见 [docs/model-packages.md](docs/model-packages.md)。

## 构建

环境要求：

- JBR 25.0.2（Android 字节码目标仍为 JVM 17）
- Gradle Wrapper 9.5.0、Android Gradle Plugin 9.3.2
- Android SDK Platform 36 与 Build Tools 36.0.0
- `arm64-v8a` Android 设备（API 28+）与 ADB

准备固定版本的模型文件（模型与 tokens 不提交到 Git，脚本校验 SHA-256 后复制到忽略目录）：

```bash
./scripts/prepare-local-asr.sh
./scripts/prepare-local-punctuation.sh
./scripts/prepare-legal-assets.sh
```

构建与测试：

```bash
export JAVA_HOME="/path/to/jbr-25.0.2"
export ANDROID_SDK_ROOT="/path/to/Android/Sdk"
export ANDROID_HOME="$ANDROID_SDK_ROOT"

./gradlew --no-daemon test lintDebug assembleDebug assembleRelease
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

生成内置模型的已签名独立 Release APK（与 GitHub Releases 使用的构建一致）：

```bash
./gradlew --no-daemon test lintRelease assembleRelease -PbundleModelsInRelease=true
```

`scripts/prepare-local-asr.sh` 校验的固定版本哈希：

| 文件 | 固定版本 | SHA-256 |
|---|---|---|
| SenseVoice 归档 | `2024-07-17 INT8` | `7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e` |
| `model.int8.onnx` | `2024-07-17 INT8` | `c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51` |
| `tokens.txt` | `2024-07-17` | `f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc` |
| Silero VAD | `silero_vad.onnx` | `9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6` |

## 安装与启用

```bash
adb install -r Voxstroke-0.4.1-arm64-v8a.apk
adb shell ime enable io.github.sterramind.voxstroke/.VoiceInputMethodService
adb shell ime set io.github.sterramind.voxstroke/.VoiceInputMethodService
```

授予麦克风权限；如系统要求，再到 Android 键盘设置中启用本输入法。要在 Fcitx5 中使用语音按钮：打开 Fcitx5 Android 设置，开启**显示语音输入按钮**，然后打开非密码输入框。

语音面板支持点击麦克风开始/停止，或长按说话、松开停止。左上角键盘按钮返回上一个输入法（没有上一个输入法记录时打开输入法选择器）；右上角退格按钮删除选区或前一个字符。

## 设置

从启动器打开 **Voxstroke**，可以调整：

- 识别模型：切换、导入（ZIP）、卸载，以及进入**模型市场**；
- 标点模式（`smart`、`auto`、`off`）、自动标点开关与智能格式化（ITN）；
- 自动纠错开关与自定义 `from=>to` 替换规则（例如 `time out=>timeout`）；
- 识别语言：自动、普通话、粤语、英语、日语、韩语；
- 大小写模式（`as_spoken`、`sentence`、`lowercase`、`uppercase`）；
- 推理提供方（`cpu`、`qnn`、`nnapi`）与线程数；
- 收音灵敏度、停顿结束时长、麦克风权限状态；
- 调试模式开关、是否保存调试音频，以及调试记录查看器。

设置保存在应用私有偏好中，下次打开语音面板时重建本地识别器后生效，全程不需要网络。

## 本地 ASR 服务

默认关闭。在**设置 → 本地 ASR 服务**中打开后，应用启动一个前台服务，在 TCP 端口（默认 `8765`）上监听，接受局域网内其他设备的识别请求。服务不会打开麦克风：客户端把自己已经录好的音频发过来，音频只在内存中解码，绝不写入磁盘。

所有请求（健康检查除外）都要带设置页里显示、可复制、可重新生成的 Bearer token。服务自身不会主动向外发起连接。

### 接口

| 方法 | 路径 | 鉴权 | 用途 |
|---|---|---|---|
| `GET` | `/health` | 无 | 存活探测，返回 `{"status":"ok","model":"…","provider":"…"}` |
| `POST` | `/v1/audio/transcriptions` | Bearer | 整段音频转写 |
| `WS` | `/v1/audio/stream` | Bearer | 流式转写 |

`POST /v1/audio/transcriptions` 接收 `multipart/form-data`，`file` 字段是 16 kHz 单声道 16-bit PCM WAV，成功返回 `200` 与 `{"text":"…"}`。错误码：`400` 音频格式不合法、`401` token 缺失或错误、`413` 请求体超过 50 MB、`415` Content-Type 不支持、`500` 识别器失败。

`WS /v1/audio/stream` 接收 16 kHz 单声道 PCM16 的二进制帧，并以文本帧 `{"type":"end"}` 结束。服务端在每段语音识别后推送 `{"type":"partial","text":"…"}`，结束时推送 `{"type":"final","text":"…"}`，然后关闭连接。同一时间只允许一个流式会话，第二个连接会收到 `{"type":"error","code":"busy"}`；不是 16-bit PCM 的数据会收到 `{"type":"error","code":"invalid_audio"}`。单个流式会话最长 600 秒音频。

### 监听地址

默认绑定 `0.0.0.0`。检测到 `tailscale0` 接口时改为绑定该接口的地址，这样服务只在 tailnet 内可达，不会暴露给整个局域网。设置页会显示实际生效的地址。

### 示例

```bash
# 健康检查（不需要 token）
curl http://PHONE:8765/health

# 整段转写
curl -X POST http://PHONE:8765/v1/audio/transcriptions \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@recording.wav"
```

音频必须是 16 kHz 单声道 16-bit PCM WAV，其他格式先用 `ffmpeg -i input -ar 16000 -ac 1 -c:a pcm_s16le out.wav` 转换。

## 离线与隐私

- `INTERNET` 权限用于用户主动发起的模型市场下载与模型目录获取；开启「远程语音服务」后，录音会以 WAV 上传到你配置的接口；开启「云端大模型润色」后，识别文本会发送到你配置的接口。两项都关闭（默认）时，不上传音频或识别文本。
- 不包含遥测或后台网络访问；「远程语音服务」与「云端大模型润色」在你开启前保持关闭。
- 音频只保存在有界内存 VAD 缓冲区和最长 30 秒的回退缓冲区中，识别后即丢弃；仅在用户开启调试记录时才会保存到本地。
- 调试记录保存在应用私有目录（`filesDir/debug_recordings/`），默认关闭，且绝不上传。
- 识别文本提交给当前 Android `InputConnection`；开启「云端大模型润色」时同时发送到你配置的接口。

更多说明见 [PRIVACY.md](PRIVACY.md) 与 [app/src/main/assets/legal/privacy_policy.txt](app/src/main/assets/legal/privacy_policy.txt)。

## 已知限制

- 安装包较大，因为内置了约 238 MB 的 ASR 模型与标点模型。
- SenseVoice 是整段离线模型，没有逐字 partial result 或 composing text；只有 VAD 检测到语音端点（默认约 700 ms 静音，可调短）后才分段提交。
- VAD 最短语音（约 256 ms）、预留音频（约 224 ms）、单段最长 15 秒固定；若 VAD 未输出任何片段，手动停止时会对完整录音执行一次回退解码。
- 当前 APK 中普通 ONNX 模型无法真正使用 QNN：QNN 需要预编译的上下文二进制以及 QNN 系统库（`libQnnHtp.so`、`libQnnSystem.so`），AAR 中不包含这些库，应用会自动回退 CPU。NNAPI 可用，但在 OnePlus 13 上实测比 CPU 慢（同一段 5.6 秒音频：CPU 约 155–166 ms，NNAPI 约 369 ms）。没有 GPU 推理提供方。
- 调试记录是排查工具：显式开启后会在本地保存本次会话的音频与识别文本。
- 仅打包 `arm64-v8a`。

## 发布流程

推送匹配 `v*` 的标签（或手动运行 `Release` 工作流）会执行测试、lint 与 `assembleRelease -PbundleModelsInRelease=true`，通过 GitHub Secrets 完成签名，并把 APK 发布到 GitHub Releases。详见 [.github/workflows/release.yml](.github/workflows/release.yml) 与 [docs/release-checklist.md](docs/release-checklist.md)。

## 许可证与上游归属

Voxstroke 是 [**Fcitx5 SenseVoice**](https://github.com/stormrise/fcitx5-sensevoice)（Copyright 2026 stormrise，Apache-2.0 许可）的派生分支，新增了模型市场下载、模型导入、标点恢复、后处理模式、调试记录，并将应用包名改为 `io.github.sterramind.voxstroke`。

原创源码和文档使用 [Apache License 2.0](LICENSE)，Copyright 2026 stormrise。原有的版权声明、[NOTICE](NOTICE) 以及 `sherpa-onnx`、ONNX Runtime、Silero VAD 和内置语音模型的第三方归属声明全部保留。第三方运行时和模型不会被重新许可，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

启动器图标使用原创矢量图。产品名称与标志属于各自所有者；Apache-2.0 不授予商标权。

## 项目政策

- [贡献指南](CONTRIBUTING.md)
- [隐私政策](PRIVACY.md)
- [安全问题报告](SECURITY.md)
- [发布检查清单](docs/release-checklist.md)
- [版本记录](CHANGELOG.md)
- [模型包格式](docs/model-packages.md)
