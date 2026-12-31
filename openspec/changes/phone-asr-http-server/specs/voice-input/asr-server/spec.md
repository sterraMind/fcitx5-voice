# Spec Delta

## ADDED Requirements

### Requirement: 可选本地 ASR HTTP 服务

应用 SHALL 提供默认关闭的本地 ASR HTTP 服务开关；仅当用户在设置页主动开启后，应用 SHALL 在设备网络接口上监听端口（默认 8765）。关闭开关、点击通知停止按钮或应用进程结束时，服务 SHALL 停止监听并释放模型；服务停止后，设置页的开关 SHALL 显示为关闭，应用 SHALL NOT 把过期的开启状态写回设置。

#### Scenario: 默认关闭
- **WHEN** 用户首次安装或升级后打开设置页
- **THEN** 「本地 ASR 服务」开关处于关闭状态，应用不监听任何端口

#### Scenario: 开启服务
- **WHEN** 用户在设置页开启「本地 ASR 服务」并授予通知权限
- **THEN** 应用启动前台服务，通知栏显示「ASR 服务运行中 · <地址>:<端口>」，`GET /health` 返回 200

#### Scenario: 停止服务
- **WHEN** 用户关闭开关或点击通知中的停止按钮
- **THEN** 应用停止前台服务，端口不再接受连接，模型与引擎资源被释放，设置页的「本地 ASR 服务」开关显示为关闭

#### Scenario: 应用进程结束后再次打开设置页
- **WHEN** 设置里服务为启用，而应用进程已经被结束（例如设备重启之后）
- **THEN** 打开设置页时开关显示为关闭，服务不会自动启动

### Requirement: OpenAI 兼容转写接口与鉴权

服务 SHALL 提供 `POST /v1/audio/transcriptions`，接受 `multipart/form-data` 上传的 16kHz 单声道 16-bit PCM WAV 文件（字段名 `file`），返回 JSON `{"text": "<识别文本>"}`。所有接口（`/health` 除外）SHALL 校验 `Authorization: Bearer <token>`；token 由应用生成并保存在应用私有存储中，可在设置页查看与复制。

#### Scenario: 合法请求
- **WHEN** 客户端携带正确 Bearer token 上传 `zh.wav`
- **THEN** 服务返回 200 与 JSON，`text` 为经过当前标点、大小写、替换规则与词库设置处理后的文本

#### Scenario: 未授权请求
- **WHEN** 客户端未携带 token 或 token 错误
- **THEN** 服务返回 401，不执行识别，不返回识别文本

#### Scenario: 非法音频
- **WHEN** 上传内容不是有效的 16-bit PCM WAV 或超过大小上限
- **THEN** 服务返回 400 或 413 与可读错误信息，不影响后续请求

### Requirement: 健康检查

服务 SHALL 提供 `GET /health`，返回 200 与 JSON，至少包含 `status`、`model`、`provider` 字段，便于客户端探测服务是否可用。

#### Scenario: 客户端探测
- **WHEN** 客户端请求 `GET /health`
- **THEN** 服务返回 `{"status":"ok","model":"<当前模型 id>","provider":"<当前 provider>"}`

### Requirement: 请求串行与设置复用

服务 SHALL 串行处理识别请求，同一时间只运行一个解码任务；识别 SHALL 使用当前选中的模型、provider、标点模式、大小写与替换规则设置。设置变化后，服务 SHALL 在下一次请求前重新加载引擎或使用新设置。

#### Scenario: 并发请求
- **WHEN** 两个客户端同时提交音频
- **THEN** 服务按到达顺序依次识别并分别返回结果，不并发调用同一个引擎实例

#### Scenario: 设置变化
- **WHEN** 用户在设置页切换模型或标点模式后发起请求
- **THEN** 下一次请求使用新设置生效

### Requirement: 前台服务与权限

服务 SHALL 以前台服务运行，Android 14 及以上声明合适的 `foregroundServiceType` 与权限，通知提供停止按钮；设置页 SHALL 在开启时请求通知权限并提示将应用加入电池优化白名单。

#### Scenario: 息屏后仍可访问
- **WHEN** 服务已开启且手机息屏，客户端通过 tailnet 地址发起请求
- **THEN** 服务在电池优化白名单下保持运行并返回识别结果

### Requirement: 隐私与文档

隐私政策与文档 SHALL 说明：开启本地 ASR 服务后，客户端上传的音频经 tailnet 传入手机并仅在内存中解码，不落盘、不上传第三方；服务默认关闭。

#### Scenario: 阅读隐私政策
- **WHEN** 用户打开隐私政策
- **THEN** 文档包含本地 ASR 服务的说明与默认关闭状态

### Requirement: 流式转写通道（WebSocket）

服务 SHALL 提供 `WS /v1/audio/stream` 端点，鉴权与 Bearer token 规则同 HTTP 接口。客户端 SHALL 以二进制帧发送 16 kHz 单声道 16-bit PCM 音频，并以文本帧 `{"type":"end"}` 结束；服务端 SHALL 以 JSON 文本帧推送 `{"type":"partial","text":...}`（每次语音段识别后的累计文本）与 `{"type":"final","text":...}`（结束时），随后正常关闭连接。同一时间只允许一个流式会话。

#### Scenario: 流式上传并按段返回
- **WHEN** 客户端携带正确 token 连接 `/v1/audio/stream`，发送包含两段语音的 PCM 音频并发送 `{"type":"end"}`
- **THEN** 服务端先推送第一段语音对应的 `partial`，再推送包含全部两段的 `final`，随后正常关闭连接

#### Scenario: 未授权握手
- **WHEN** 客户端未携带 token 或 token 错误发起 WebSocket 升级
- **THEN** 服务端拒绝升级并返回 401

#### Scenario: 并发流式会话
- **WHEN** 已有流式会话时第二个客户端发起流式连接
- **THEN** 服务端发送 `{"type":"error","code":"busy"}` 并关闭第二个连接，第一个会话不受影响

#### Scenario: 非 16 kHz 单声道 PCM
- **WHEN** 客户端发送的二进制帧内容不是 16-bit PCM
- **THEN** 服务端发送 `{"type":"error","code":"invalid_audio"}` 并关闭连接

### Requirement: 服务端引擎遵循模型驻留档位

本地 ASR 服务运行期间，服务端引擎 SHALL 遵循设置页「模型驻留」档位（见 `model-residency-setting`）：非「常驻」时在最后一次请求完成后按时限释放，下一次请求自动重载；「常驻」时在服务停止时释放。

#### Scenario: 空闲释放后自动重载
- **WHEN** 服务开启、档位为「5 分钟」，一个请求完成 5 分钟内没有新请求，之后再发起请求
- **THEN** 空闲到期时引擎被释放；下一次请求自动重新加载引擎并返回识别结果

#### Scenario: 服务停止释放
- **WHEN** 用户停止服务或点击通知停止按钮
- **THEN** 服务停止监听并释放引擎
