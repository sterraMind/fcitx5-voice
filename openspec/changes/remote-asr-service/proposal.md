# Proposal: remote-asr-service

## Why

Voxstroke 目前的识别完全在设备本地完成：用户必须先在模型市场下载模型，低内存设备装载 238 MB 的 SenseVoice 模型后可用内存紧张。项目已经内置了 OpenAI 兼容的本机 ASR HTTP 服务端（`phone-asr-http-server` 变更），另一台装了 Voxstroke 的设备（或任何兼容该协议的转写服务）可以充当识别引擎。提供「使用远程语音服务」开关后，用户可以选择完全使用云端 ASR：本地不再加载模型、不做本地推理，避免装载大模型带来的内存与延迟负担。

音频离开设备是重大隐私行为变化，因此开启开关前必须弹出警告并经用户确认；隐私文档（PRIVACY.md、隐私政策、README）必须同步描述新行为，保证 Issue #1 反映的「文案与实际行为不一致」不再发生。

## What Changes

- 设置页新增「远程语音服务」分区：开关（默认关）、服务地址（base URL，例如 `http://100.64.0.8:8765`）、访问令牌（可选）。
- 开启远程语音服务后：
  - 输入法服务不初始化、不预热、不加载任何本地 ASR 模型（不出现 `MODEL_INIT_*`、`WARM_START` 日志）。
  - 录音结束后把本段音频（WAV：PCM16、16 kHz、单声道）以 `multipart/form-data` 字段 `file` 发送到 `{base}/v1/audio/transcriptions`，令牌非空时附 `Authorization: Bearer <token>`。
  - 返回 JSON 的 `text` 字段原样上屏；标点、大小写、替换规则由服务端按它自己的设置处理。
  - 不做自动回退到本地模型；请求失败时在状态行提示错误，不上屏、不崩溃。
- 用户打开开关时弹出 AlertDialog 警告，说明录音音频会发送到用户填写的服务接口且不再使用本机模型识别；点「确认」才生效，点「取消」保持关闭。关闭开关不需要警告。
- 明文 HTTP 支持：远程服务地址通常是局域网/Tailnet 的 `http://` URL，应用通过 `network_security_config` 按系统默认策略放行用户配置的明文请求（见 design.md）。
- 新增日志事件 `REMOTE_ASR_ENABLED`、`REMOTE_ASR_REQUEST`、`REMOTE_ASR_DONE`、`REMOTE_ASR_FAILED`；不记录音频内容与转写文本。
- 同步更新 PRIVACY.md、app/src/main/assets/legal/privacy_policy.txt、README.md、README.zh-CN.md、docs/architecture.md、docs/google-play-listing.md 与四语言字符串。

## Impact

- 受影响 specs：`voice-input`（新增远程识别行为）、`asset-direct-model-loading`（远程模式不加载本地模型，属新增约束）。
- 受影响代码：`AppSettings.kt`（新设置键）、`VoiceInputMethodService.kt`（识别路径分流）、新文件 `RemoteAsrClient.kt`（HTTP 客户端）、`SettingsActivity.kt` 与 `activity_settings.xml`（设置分区与警告对话框）、`AndroidManifest.xml` 与 `network_security_config.xml`（明文 HTTP）、四语言 `strings.xml`。
- 新增单元测试（不新增依赖，使用 JVM 自带 `com.sun.net.httpserver.HttpServer`）。
