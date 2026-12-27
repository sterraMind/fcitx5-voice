# Proposal

## Why

手机（小米 10S）上已安装本项目应用并具备 SenseVoice、标点、替换规则与模型市场能力。让手机在 tailnet 内提供可选的本地 ASR HTTP 服务，可以让电脑等其他设备复用手机上已经选好的模型与后处理设置，不必在每台设备上重复下载模型。该服务默认关闭、仅用户主动开启后监听，符合项目「默认离线、仅用户主动操作时联网」的边界。

## What Changes

- 应用内新增可选的本地 HTTP 服务（前台服务）：提供 `GET /health` 与 OpenAI 兼容的 `POST /v1/audio/transcriptions`（multipart 上传 WAV/PCM16 16kHz 单声道音频，返回 `{"text": "..."}`）。
- 鉴权：设置页生成/显示/复制 Bearer Token，所有接口校验 `Authorization: Bearer <token>`，未授权返回 401。
- 设置页新增「本地 ASR 服务」分区：总开关（默认关闭）、监听端口（默认 8765）、Token 显示与复制、tailnet 地址提示、通知权限与电池优化提示；隐私政策与文档同步说明。
- 前台服务通知常驻显示「ASR 服务运行中 · <ip>:<port>」并提供停止按钮；Android 14+ 声明前台服务类型与对应权限。
- 请求串行处理，复用 `ModelManager`、`RecognizerCache`、`SherpaAsrEngine`、`PunctuationProcessor`、`TextPostProcessor` 与当前设置（模型、标点模式、大小写、替换规则、provider）。
- 更新隐私政策与文档：开启后音频经 tailnet 从客户端传入手机，仅在内存中解码，不落盘。

## Impact

- 新增 `AsrHttpServer.kt`、`AsrServerService.kt`、设置页控件与四语言 strings、`AndroidManifest.xml` 权限与 service 声明、隐私文档与 README。
- 行为变化：默认行为不变（服务关闭）；开启后手机在 tailnet 地址上监听端口，需要前台服务与通知权限。
