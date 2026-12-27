# Design

## Context

手机端（小米 10S）应用当前已具备 `ModelManager`、`RecognizerCache`、`SherpaAsrEngine`、`PunctuationProcessor`、`TextPostProcessor` 与 `AppSettings`。没有现成 HTTP 服务端代码，也没有前台服务；`AndroidManifest.xml` 已有 `INTERNET` 权限（仅用于模型下载），没有 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE` 与 `POST_NOTIFICATIONS`。项目约束为默认离线、音频不落盘、日志不含原始音频与完整转写文本、仅 `arm64-v8a`、minSdk 28、targetSdk 36。

## Goals / Non-Goals

**Goals:**
- 在 App 内提供默认关闭、用户主动开启的本地 ASR HTTP 服务，供 tailnet 内客户端复用手机上的模型与后处理设置。
- 提供最小且稳定的接口：`GET /health`、`POST /v1/audio/transcriptions`，Bearer token 鉴权。
- 复用现有引擎与设置，不引入新模型格式，不把音频写入磁盘。
- 前台服务在息屏/锁屏下保持可用，通知栏可一键停止。

**Non-Goals:**
- 不做流式 WebSocket、不做公网暴露、不做账号系统、不做多用户。
- 不修改模型推理逻辑与模型市场。
- 不默认开启服务，不自动修改电池优化设置。

## Decisions

### 决策 1：手写最小 HTTP 服务，不引入第三方服务端库

使用 `java.net.ServerSocket` 与线程池实现最小 HTTP/1.1 服务端：解析请求行、头部与 `Content-Length`，支持 `GET /health`、`POST /v1/audio/transcriptions`，读取 multipart 的 `file` 字段（也兼容 `Content-Type: audio/wav` 原始上传）。请求体上限 50MB，连接与读取设置超时。选择手写而不是引入 NanoHTTPD/Ktor：接口只有两个，避免新依赖与供应链风险；解析器集中在 `AsrHttpServer.kt`，便于单元测试。

### 决策 2：服务生命周期与前台服务

`AsrServerService` 作为前台服务运行：`onStartCommand` 中调用 `startForeground` 并显示「ASR 服务运行中 · <ip>:<port>」通知（带停止 action）；`onDestroy` 中停止 server、关闭线程池并释放引擎。Manifest 声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS` 权限与 `android:foregroundServiceType="specialUse"`，并添加 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 属性说明用途为「local ASR HTTP server」。设置页在开启前请求通知权限（API 33+），并提示把应用加入电池优化白名单。

### 决策 3：网络绑定与鉴权

默认绑定 `0.0.0.0`（端口来自设置，默认 8765），若检测到 `tailscale0` 接口的 IPv4 地址则优先绑定该地址并在设置页与通知中显示 `http://<tailscale-ip>:<port>`；无 tailscale 接口时显示 LAN 地址提示。首次开启时生成 32 字节随机 token（Base64 URL-safe），存入应用私有 SharedPreferences，设置页可显示与复制；所有接口除 `/health` 外校验 `Authorization: Bearer <token>`，不匹配返回 401。

### 决策 4：引擎与设置复用

`AsrServerService` 在启动时根据 `AppSettings.load()` 解析当前模型并初始化 `SherpaAsrEngine`（带标点处理器），请求通过单线程 executor 串行执行：`acceptAudio` 分块喂入 PCM（每块 16000 采样）后 `finish()` 取文本。每次请求前比较当前设置快照（模型 id、provider、numThreads、标点模式、大小写、替换规则、语言、ITN），有变化则释放旧引擎并按新设置重建；引擎初始化失败时返回 503 并保留可读错误。服务停止时释放引擎。

### 决策 5：音频格式与 WAV 解码

接受 16-bit PCM WAV（单声道或立体声，取第一声道；采样率非 16000 时线性重采样到 16000），复用/抽取 `ModelSelfTestActivity` 中的 WAV 解析逻辑到主源码 `PcmWav.kt` 以便单测与服务共用。非 WAV 或格式不支持返回 400。

## Risks / Trade-offs

- 手机息屏后系统可能冻结后台网络：前台服务 + 电池优化白名单提示缓解；仍可能因厂商省电策略被限制，文档说明排查方法。
- 服务监听 `0.0.0.0` 时同一局域网内设备也可访问：token 鉴权 + 设置页提示；检测到 tailscale0 时优先绑定该地址。
- 大音频或长语音占用内存与时间：限制 50MB 请求体、串行处理、返回明确错误。
- 引擎与 IME 同时使用会占用额外内存：服务仅在开启时加载引擎，停止即释放；可在设置页提示。

## Migration Plan

新功能默认关闭，不影响现有离线输入法行为。开启后新增通知权限请求。升级无需迁移数据；token 在首次开启时生成。

## Open Questions

- 是否需要流式结果（WebSocket/SSE）作为后续变更，当前首版仅整段上传。
