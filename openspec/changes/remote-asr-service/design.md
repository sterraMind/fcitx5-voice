# Design: remote-asr-service

## Context

- main 已有 OpenAI 兼容的本机 ASR HTTP 服务端（`AsrHttpServer.kt`：`GET /health`、`POST /v1/audio/transcriptions`，multipart 字段 `file`，WAV/PCM16 16 kHz 单声道，Bearer Token，返回 `{"text":"..."}`，错误码 400/401/413/415/500/503）。本变更实现该协议的客户端方向：本机输入法把录音发给远端服务。
- 录音管线（`PcmAudioRecorder.kt`）按约 100 ms 一块回调 `ShortArray`（PCM16 样本）；本地识别时样本直接进 `SherpaAsrEngine.acceptAudio`。
- `VoiceInputMethodService.kt` 的模型装载入口：`initializeAsr`（`onCreate`、`onStartInputView`、`reloadAsrIfSettingsChanged`、`beginRecording`）、`prewarmAsr`（设置变更、`session_end`）、`ensureCachedEngine`（缓存命中记 `MODEL_INIT_REUSED`，构建记 `WARM_START`→`WARM_READY`）。
- `startRecording` 当前以 `asrEngine ?: return` 为前提；`beginRecording` 以 `asrReady` 为门。远程模式需要绕开这两个本地引擎前提。
- targetSdk 36；Android 9+ 默认拒绝明文 HTTP，而 Tailnet/局域网地址通常是 `http://100.64.x.x:8765`。

## 决策

### 决策 1：识别路径分流抽成纯函数（决策单测的落点）

新增纯函数 `VoiceAsrMode.decide(remoteAsrEnabled: Boolean): VoiceAsrMode`（`LOCAL_ENGINE` / `REMOTE_SERVICE`，另有 `isValidBaseUrl(baseUrl)` 与 `endpointOf(baseUrl)` 两个独立纯函数）：

- `remoteEnabled == false` → `LocalEngine`（与现状完全一致）。
- `remoteEnabled == true` 且 base URL 是合法的 http/https URL → `RemoteService`。
- `remoteEnabled == true` 但 base URL 非法或为空 → `RemoteService`（录音后请求失败、状态行提示 `invalid_url`），不做本地回退。这样「开关位置」是行为的唯一来源：用户开了开关就绝不加载本地模型，即使地址填错。错误反馈发生在请求阶段而不是静默回退。

`initializeAsr` / `prewarmAsr` / `beginRecording` / `startRecording` / `finishRecognition` 均以该函数的结果分流，保证「开关开启时不走本地模型初始化」可由 JVM 单测覆盖（不依赖 Android 类型）。

### 决策 2：远程模式不用本地 VAD，整段录音内存累积后单次上传

任务允许「本地 VAD 分段只用于判断说话起止，可以继续使用」，但 sherpa-onnx Silero VAD 模型属于 ASR 模型包（`SherpaAsrEngine` 从 `model.files["vad"]` 加载，经 `ModelManager.resolve`）：使用本地 VAD 就必须加载模型包，直接违背「本地不再加载模型、不做本地推理」的验收口径（VAD 也是一次神经网络推理）。取舍：

- 远程模式不加载 VAD；`PcmAudioRecorder` 回调的样本累积到会话级内存缓冲（`ByteArrayOutputStream` 风格的分块数组，仅内存）。
- 录音停止（非取消）后，把累积的 PCM 编码为 WAV 并单次上传。
- 代价：远程模式没有分段增量上屏（整段说完后一次性出结果）；单段时长受 10 MB 上限约束（PCM16/16 kHz 单声道约 32 KB/s，约 5 分 27 秒）。超限在停止时判定并提示 `audio_too_large`，不发送。
- 取消录音（RECORD_CANCEL、面板关闭）直接丢弃缓冲，不发送。
- 分段增量上屏需要本地 VAD 或服务端流式协议（`WS /v1/audio/stream` 已存在），留作后续变更，不在本范围。

### 决策 3：明文 HTTP 放行

用户自填的服务地址在编译期不可知（Tailnet IP、局域网主机名、自建域名都可能出现），`network_security_config` 的域名白名单无法覆盖任意输入；`HttpURLConnection` 也没有按 URL 放行明文的 API。因此采用全局放行：`res/xml/network_security_config.xml` 写 `<base-config cleartextTrafficPermitted="true">`，并在 `AndroidManifest.xml` 声明 `android:networkSecurityConfig="@xml/network_security_config"`。不用 `android:usesCleartextTraffic="true"`（API 28 起已被 network security config 取代，二者并存时 config 优先）。这是在「任意用户输入地址」约束下的唯一可行做法；代价是明文放行全局生效，已写入隐私文档：应用自身只按用户显式配置发起远程识别与云端润色请求，且默认功能全部离线。

### 决策 4：远程客户端复用 `HttpURLConnection` + `Json`，无新依赖

`RemoteAsrClient.kt` 参照 `OpenAiCompatibleLLMProvider.kt` 的写法：

- `HttpURLConnection`，`connectTimeout = readTimeout = 30_000`。
- 手工构造 multipart 边界（`--voxstroke-remote-asr-<随机十六进制>`），`Content-Type: multipart/form-data; boundary=<boundary>`，part 头 `Content-Disposition: form-data; name="file"; filename="audio.wav"` 与 `Content-Type: audio/wav`。
- 令牌非空时加 `Authorization: Bearer <token>`。
- 响应用既有 `Json.parse` 解析 `{"text": ...}`；缺字段、非 JSON、HTTP 非 2xx 一律映射为失败原因。
- 错误映射：401 → `auth_rejected`；413 → `server_rejected`；415 → `server_rejected`；400 → `bad_request`；5xx → `server_error`；超时（`SocketTimeoutException`）→ `timeout`；`IOException` → `network_error`；URL 非法（构造阶段抛 `IllegalArgumentException`/`MalformedURLException`）→ `invalid_url`；音频超 10 MB → `audio_too_large`。
- WAV 编码复用 `PcmWav.TARGET_SAMPLE_RATE` 的既定格式（PCM16/16 kHz/单声道），新增 `encodeWav(samples: ShortArray): ByteArray`（44 字节 RIFF 头 + little-endian 数据），与现有 `PcmWav.fromWav` 解码互为镜像。
- 可测性：请求构造与响应解析拆成纯函数（`buildMultipartBody`、`parseTranscriptionResponse`），JVM 单测不需要 Android 类型；端到端错误映射用 JDK 自带 `com.sun.net.httpserver.HttpServer` 起本地服务。

### 决策 5：设置存储与迁移

- `AppSettings` 新增 `RemoteAsrSettings(enabled: Boolean = false, baseUrl: String = "", token: String = "")` 与键 `remote_asr_enabled` / `remote_asr_base_url` / `remote_asr_token`，读写函数对齐 `LlmSettings` 写法。
- 不加入 `ASR_PREF_KEYS`：该集合驱动 `prewarmAsr("settings_changed")`，远程模式下预热必须被跳过；开关与地址变更由设置页直接生效（下一次面板打开重新分流），不需要监听器触发预热。
- `SettingsTransfer`（导出/导入 JSON）同步支持新设置，保持备份完整性。

### 决策 6：日志事件与隐私边界

- `REMOTE_ASR_ENABLED host=<host>:<port>`：远程模式首次生效时（`initializeAsr` 分流结果为 RemoteService 且端点与上次记录不同）记录一次，避免每次面板打开刷屏。
- `REMOTE_ASR_REQUEST bytes=<n>`：发送前记录编码后 WAV 字节数。
- `REMOTE_ASR_DONE http=<code> ms=<ms>`：收到响应后记录。
- `REMOTE_ASR_FAILED reason=<reason>`：失败时记录；HTTP 错误原因后附 `http=<code>`。
- host/port 只取 URL 的 host 与端口号，不含路径与查询参数；日志绝不包含音频内容与转写文本（与项目既有约定一致）。

### 决策 7：状态行与错误提示

- 远程模式录音停止后进入「上传识别中」状态（新增 `status_remote_processing` 文案，不用现有 `status_processing`「Recognizing offline…」，避免文案与实际不符）。
- 失败在状态行展示 `status_remote_asr_failed` + 原因 hint；文本不上屏；不改变录音代次语义（失败后可直接重录）。

## Risks / Trade-offs

- 整段上传比分段上传延迟高（一次性出结果）；换来「不加载任何本地模型」的确定性，且服务端流式协议已存在，后续可增量演进。
- 明文放行是全局的（`base-config`），略宽于按域名放行；用户自填地址在编译期不可知，静态白名单无法覆盖。已在隐私文档中写明边界。
- 远程服务地址与令牌保存在 SharedPreferences 明文中（与现有 LLM 设置、本地 ASR 服务 token 一致）；不新增加密依赖。
- 10 MB 上限拒绝超长录音而非分段发送，行为可预期但用户需分段口述；提示文案会写明上限。
