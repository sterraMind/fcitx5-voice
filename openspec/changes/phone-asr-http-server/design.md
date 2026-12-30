# Design

## Context

手机端（小米 10S）应用当前已具备 `ModelManager`、`RecognizerCache`、`SherpaAsrEngine`、`PunctuationProcessor`、`TextPostProcessor` 与 `AppSettings`。没有现成 HTTP 服务端代码，也没有前台服务；`AndroidManifest.xml` 已有 `INTERNET` 权限（仅用于模型下载），没有 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE` 与 `POST_NOTIFICATIONS`。项目约束为默认离线、音频不落盘、日志不含原始音频与完整转写文本、仅 `arm64-v8a`、minSdk 28、targetSdk 36。

## Goals / Non-Goals

**Goals:**
- 在 App 内提供默认关闭、用户主动开启的本地 ASR HTTP 服务，供 tailnet 内客户端复用手机上的模型与后处理设置。
- 提供稳定接口：`GET /health`、`POST /v1/audio/transcriptions`、流式 `WS /v1/audio/stream`，Bearer token 鉴权。
- 服务端库使用维护中、功能齐全、支持 WebSocket 的 Kotlin/Android 可用的服务端框架。
- 复用现有引擎与设置，不引入新模型格式，不把音频写入磁盘。
- 服务端引擎遵循「模型驻留」档位（`model-residency-setting`），与 IME 共享同一份 `RecognizerCache`。
- 前台服务在息屏/锁屏下保持可用，通知栏可一键停止。

**Non-Goals:**
- 不做公网暴露、账号系统、多用户。
- 不做逐字流式输出（SenseVoice 是离线非流式模型；流式输出粒度是 VAD 语音段）。
- 不修改模型推理逻辑与模型市场。
- 不默认开启服务，不自动修改电池优化设置。

## Decisions

### 决策 1：引入 Ktor Server（CIO 引擎 + WebSockets），替代 NanoHTTPD 与手写 ServerSocket

候选与事实（抓取日期 2026-12-30，来源 GitHub API 与 Maven Central）：

| 候选 | 最新版本（日期） | 仓库活跃度 | 协议能力 | 备注 |
| --- | --- | --- | --- | --- |
| Ktor Server | 3.6.3（2026-12-17） | 14632 stars，最后推送 2026-12-29 | HTTP 路由、multipart、WebSocket 一等支持 | Apache-2.0；jar：core 1004 KB + cio 118 KB + websockets 55 KB（R8 后更小）；协程原生 |
| NanoHTTPD | 2.3.1（2016-08-12） | 7237 stars，最后推送 2023-07-25 | HTTP（含 multipart）+ 可选 WebSocket 模块 | BSD-3；jar 50 KB + 21 KB；主版本 10 年未发新版，弃用 |
| Jetty | 12.1.16（2026-12-04） | 4113 stars，活跃 | HTTP + WebSocket | Jakarta Servlet 栈，偏服务端部署，Android 嵌入式不常见 |
| Java-WebSocket | 1.6.1（2026-12-22） | 10788 stars，MIT | 仅 WebSocket | 没有 HTTP 路由/multipart，需再配一个 HTTP 库 |
| AndroidAsync | 3.1.0（2020-11-08） | GitHub 仓库 404 | HTTP + WebSocket | 已不维护 |

选择 Ktor 3.6.x：唯一同时满足「在维护」「HTTP 与 WebSocket 都是内置」「纯 Kotlin 适合 Android 内嵌」的候选。构建约束：项目用 AGP 9.4.1 内置 Kotlin，jvmTarget 17；Ktor 3.6 的 Kotlin 元数据与 AGP 内置 Kotlin 版本的兼容性在任务 2 用一次 `:app:compileDebugKotlin` 验证，若不兼容则降到 Ktor 3.3.x 或 3.4.x 再验证。

用法：`embeddedServer(CIO, port = port, host = bindHost) { ... }`，路由 `GET /health`、`POST /v1/audio/transcriptions`、`webSocket("/v1/audio/stream")`；WebSocket 依赖 `ktor-server-websockets`。`AsrHttpServer.kt` 只写路由、鉴权与业务。

### 决策 2：服务生命周期与前台服务

`AsrServerService` 作为前台服务运行：`onStartCommand` 中调用 `startForeground` 并显示「ASR 服务运行中 · <ip>:<port>」通知（带停止 action）；`onDestroy` 中停止 server、关闭线程池并释放引擎。Manifest 声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS` 权限与 `android:foregroundServiceType="specialUse"`，并添加 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 属性说明用途为「local ASR HTTP server」。设置页在开启前请求通知权限（API 33+），并提示把应用加入电池优化白名单。

### 决策 3：网络绑定与鉴权

默认绑定 `0.0.0.0`（端口来自设置，默认 8765），若检测到 `tailscale0` 接口的 IPv4 地址则优先绑定该地址并在设置页与通知中显示 `http://<tailscale-ip>:<port>`；无 tailscale 接口时显示 LAN 地址提示。首次开启时生成 32 字节随机 token（Base64 URL-safe），存入应用私有 SharedPreferences，设置页可显示与复制；所有接口除 `/health` 外校验 `Authorization: Bearer <token>`，不匹配返回 401。WebSocket 握手在升级前校验同一头部，不匹配直接返回 401 拒绝升级；不接受查询参数传 token（避免出现在日志里）。

### 决策 4：引擎与设置复用

`AsrServerService` 根据 `AppSettings.load()` 解析当前模型并通过共享的 `RecognizerCache`（与 `VoiceInputMethodService` 同一进程、同一缓存）取得 `SherpaAsrEngine`，请求经单线程 executor 串行执行：`acceptAudio` 分块喂入 PCM（每块 16000 采样）后 `finish()` 取文本。每次请求前比较当前设置快照（模型 id、provider、numThreads、标点模式、大小写、替换规则、语言、ITN），有变化则驱逐旧引擎并按新设置重建；引擎初始化失败时返回 503 并保留可读错误。服务端对共享引擎的占用用 `model-residency-setting` 的 `EngineResidency.acquire("server")` / `release("server")` 标记：非「常驻」档位在最后一次请求完成后按同一档位时长计时释放（`engineCache.release()`），下一次请求自动重载；「常驻」档位在服务停止时才释放。服务停止时同时 `engineCache.evict(当前模型)`，保证 IME 与服务的引擎都被放掉。

### 决策 5：音频格式与 WAV 解码

接受 16-bit PCM WAV（单声道或立体声，取第一声道；采样率非 16000 时线性重采样到 16000），复用/抽取 `ModelSelfTestActivity` 中的 WAV 解析逻辑到主源码 `PcmWav.kt` 以便单测与服务共用。非 WAV 或格式不支持返回 400。

### 决策 6：流式转写通道（WebSocket）

- 端点 `ws://<host>:<port>/v1/audio/stream`，鉴权同决策 3。
- 客户端发二进制帧：16-bit 小端 PCM、16 kHz、单声道，帧大小任意（服务端按字节流拼接，奇数字节帧与下一帧合并）。客户端发文本帧 `{"type":"end"}` 表示结束。
- 服务端发文本帧：
  - `{"type":"partial","text":"<累计文本>"}`：每段语音在 VAD 判定结束后用当前离线模型识别，结果经当前后处理（标点、大小写、替换规则、语言、ITN）后累加到已有文本并推送；`text` 是含之前所有段的完整文本。
  - `{"type":"final","text":"<完整文本>"}`：收到 `end` 后推送，随后以正常关闭码 1000 关闭连接。
  - `{"type":"error","code":"busy","message":"..."}`：同一时间只允许一个流式会话，第二个连接在握手成功后发送该消息并以 1013 关闭。
- 分段使用引擎已加载的 silero VAD；VAD 未配置时整段作为一段，只在 `end` 时产出 `final`。
- 顺序：流式会话期间占住单线程 executor，期间的 HTTP 转写请求排队等待流式会话结束；分段识别也在同一 executor 上执行，避免两个任务同时用同一个 recognizer。
- 延迟：`partial` 的粒度为一次语音段结束（VAD 静音阈值）；这不是逐字流式，文档与设置页说明里要写明。

## Risks / Trade-offs

- 手机息屏后系统可能冻结后台网络：前台服务 + 电池优化白名单提示缓解；仍可能因厂商省电策略被限制，文档说明排查方法。
- 服务监听 `0.0.0.0` 时同一局域网内设备也可访问：token 鉴权 + 设置页提示；检测到 tailscale0 时优先绑定该地址。
- 大音频或长语音占用内存与时间：限制 50MB 请求体、串行处理、流式会话限制单段音频总长度（例如 10 分钟）并返回明确错误。
- 引擎与 IME 共用 `RecognizerCache`：服务端驱逐正在被 IME 使用的引擎会有竞争，靠 `EngineResidency` 的 `activeOwners` 保证另一侧占用时不释放。
- Ktor 引入的 APK 体积增量（多个 jar + 协程依赖）在任务 2 记录实际增量，超过 2 MB 时评估 ProGuard 规则。

## Migration Plan

新功能默认关闭，不影响现有离线输入法行为。开启后新增通知权限请求。升级无需迁移数据；token 在首次开启时生成。之前的 NanoHTTPD spike 分支 `feat/nanohttpd-asr-server` 不并入，实施时关闭。

## Open Questions

- Ktor 3.6.3 与 AGP 9.4.1 内置 Kotlin 的兼容性（任务 2 验证）。
- 流式 `partial` 是否需要对每段尾部边界做重叠（VAD 段之间可能截断连读）：首版不做重叠，实测后再定。
