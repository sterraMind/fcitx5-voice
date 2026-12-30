# Proposal

## Why

手机（小米 10S）上已安装本项目应用并具备 SenseVoice、标点、替换规则与模型市场能力。让手机在 tailnet 内提供可选的本地 ASR HTTP 服务，可以让电脑等其他设备复用手机上已经选好的模型与后处理设置，不必在每台设备上重复下载模型。该服务默认关闭、仅用户主动开启后监听，符合项目「默认离线、仅用户主动操作时联网」的边界。

用户补充要求（2026-12-30）：服务端库要用维护中的、功能较全、至少支持流式协议的库（NanoHTTPD 2.3.1 是 2016-08-12 发布的版本，予以弃用）；服务端的模型驻留要跟设置页的「模型驻留」档位联动（见 `model-residency-setting`）。

## What Changes

- 应用内新增可选的本地 HTTP 服务（前台服务）：提供 `GET /health` 与 OpenAI 兼容的 `POST /v1/audio/transcriptions`（multipart 上传 WAV/PCM16 16kHz 单声道音频，返回 `{"text": "..."}`）。
- 新增流式转写通道 `WS /v1/audio/stream`：客户端以二进制帧发送 16 kHz 单声道 16-bit PCM，服务端以 JSON 文本帧推送 `partial`（每段语音在 VAD 判定结束后识别出的累计文本）与 `final`（收到 `{"type":"end"}` 后）。
- 服务端库从 NanoHTTPD 改为 Ktor Server（CIO 引擎 + WebSockets 模块），候选对比见 `design.md` 决策 1。
- 鉴权：设置页生成/显示/复制 Bearer Token，所有接口校验 `Authorization: Bearer <token>`，未授权返回 401，WebSocket 握手同样校验。
- 设置页新增「本地 ASR 服务」分区：总开关（默认关闭）、监听端口（默认 8765）、Token 显示与复制、tailnet 地址提示、通知权限与电池优化提示；隐私政策与文档同步说明。
- 前台服务通知常驻显示「ASR 服务运行中 · <ip>:<port>」并提供停止按钮；Android 14+ 声明前台服务类型与对应权限。
- 请求串行处理，复用 `ModelManager`、`RecognizerCache`、`SherpaAsrEngine`、`PunctuationProcessor`、`TextPostProcessor` 与当前设置（模型、标点模式、大小写、替换规则、provider）。
- 服务端引擎遵循设置页的「模型驻留」档位（`model-residency-setting`）：非「常驻」时在最后一次请求完成后按时限释放，下一次请求自动重载；「常驻」时服务停止才释放。
- 更新隐私政策与文档：开启后音频经 tailnet 从客户端传入手机，仅在内存中解码，不落盘。

## Impact

- 新增 `AsrHttpServer.kt`、`AsrServerService.kt`、设置页控件与四语言 strings、`AndroidManifest.xml` 权限与 service 声明、隐私文档与 README；`app/build.gradle.kts` 引入 Ktor Server（`ktor-server-core`、`ktor-server-cio`、`ktor-server-websockets` 及测试依赖）。
- 行为变化：默认行为不变（服务关闭）；开启后手机在 tailnet 地址上监听端口，需要前台服务与通知权限。
- 流式通道的 `partial` 粒度是一次 VAD 语音段（SenseVoice 是离线非流式模型，不能逐字出中间结果）；需要逐字流式需要另换流式模型，不在本变更范围。
