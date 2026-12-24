# Proposal

## Why

现有 Android 离线语音输入项目 `fcitx5-sensevoice` 已经具备离线录音、VAD 分段、SenseVoice 识别和输入法会话保护，但模型随 APK 打包、模型选择固定、缺少自动标点与多语言方言管理，也没有 GPU 或 NPU 加速路径。用户需要一款面向 AI Agent 对话的开源离线语音输入法：APK 不内置模型，用户可按质量、速度和语言选择模型，识别结果自动带标点，并且后续能以共享 Rust 核心扩展到多端。

2026-12-22 的公开资料调研显示，Typeless、Wispr Flow、Aqua Voice 与 Willow Voice 以云端处理为主；Superwhisper 支持本地 Whisper 模型，但应用闭源且没有模型目录管理；开源 Android 输入法中，Transcribro 只支持英语，Offline Voice Input 不支持英语，Sayboard 已经停滞，本项目仍处于 Alpha 且英文质量尚未验证。调研没有发现同时提供离线本地识别、自动标点与文本规范化、多语言与方言、用户可管理的模型目录以及可扩展 Rust 核心的 Android 产品。本项目因此以“100% 离线、音频不出设备、除用户主动下载模型外不联网、模型由用户管理”作为主要差异化定位。

## What Changes

- 将现有单模型、打包进 APK 的语音输入应用改造为“模型按需下载、可本地导入”的语音输入平台，APK 本体不携带模型权重。
- 新增模型管理器：模型目录、质量与速度标签、语言与方言声明、许可证展示、下载与断点续传、哈希校验、存储管理与删除。
- 新增自动标点、大小写与文本规范化能力，覆盖中英文混合与纯英文场景，并用固定语料评估候选模型。
- 建立 Rust 推理核心与 Kotlin Android 外壳的边界：Rust 负责音频前处理、VAD、推理编排、解码与运行时抽象；Kotlin 负责输入法服务、界面、权限与生命周期；首版使用 sherpa-onnx 官方 Rust crate 与 JNI/C ABI 桥接。
- 提供 CPU 必选路径，并探测可用 GPU 或 NPU 加速后端，失败时回退 CPU；首版以 sherpa-onnx CPU 与 SenseVoiceSmall INT8 为默认组合，QNN NPU 作为后续验证路径；在 测试机 B 上建立可重复的基准与回归门槛。
- 以 OpenSpec 管理需求、设计与任务；以功能分支、语义化版本、变更日志和发布检查表管理演进。
- 初始交付范围为 Android；共享核心接口为后续桌面端与其他端保留扩展点，但首版不交付多端客户端。

## Capabilities

### New Capabilities

- `voice-input/ime-session`: Android 语音输入法的录音、VAD 分段、识别结果提交、输入会话隔离、取消、离线隐私与异常处理。
- `voice-input/transcription`: 语音识别、自动标点、大小写与文本规范化、多语言与方言配置、模型与语言兼容性。
- `voice-input/model-manager`: 模型目录、按需下载与本地导入、完整性校验、存储生命周期、质量速度标签与许可证展示。
- `voice-input/inference-runtime`: Rust 核心、Kotlin 绑定、CPU 必选路径、GPU 或 NPU 探测与回退、取消、资源释放与可观测性。
- `voice-input/benchmark`: 固定语料与设备上的识别质量、标点、延迟、实时率、内存与温升基准，以及回归门槛。
- `voice-input/privacy-compliance`: 离线与权限边界、音频与日志隐私、开源许可证与模型许可证合规。

### Modified Capabilities

（当前项目没有已归档的 OpenSpec 主规范，本变更全部为新能力。）

## Impact

- 影响 `app/src/main/java/com/fcitx5sensevoice/` 下的输入法服务、引擎、模型管理、设置与界面代码，以及 `app/src/test/` 测试。
- 新增 Rust 核心工作区、Android 跨语言绑定、模型清单与模型管理器模块；具体 crate 与构建方式在 design.md 中确定。
- 变更 Android 权限与网络边界：默认离线，仅在用户主动下载或更新模型时使用网络；需要更新隐私说明与发布检查表。
- 替换上游应用标识与名称，保留 `LICENSE`、`NOTICE`、`THIRD_PARTY_NOTICES.md` 并补充新依赖与模型许可；避免并入 GPL-3.0 代码，模型权重与微调衍生权重单独审计许可。
- 基准设备为 测试机 B；基准脚本与结果记录方式纳入仓库文档。
