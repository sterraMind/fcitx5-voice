# Spec Delta

## ADDED Requirements

### Requirement: 远程语音服务开关默认关闭

设置页 SHALL 提供「远程语音服务」分区，包含开关、服务地址（base URL）与可选访问令牌。开关 SHALL 默认关闭；开关关闭时，应用 SHALL 保持现有行为不变：本地模型加载、预热、本地推理与日志事件（`MODEL_INIT_*`、`WARM_*`、`RECORD_*`）均与引入本功能之前一致，且不发出任何网络请求。

#### Scenario: 默认关闭

- **WHEN** 用户首次安装或升级后打开设置页
- **THEN** 「远程语音服务」开关处于关闭状态，服务地址与令牌输入框为空

#### Scenario: 关闭开关时行为不变

- **WHEN** 远程语音服务开关处于关闭状态，用户打开输入法面板并录音
- **THEN** 本地模型照常加载与预热（日志出现 `MODEL_INIT_*`、`WARM_*`），识别在本机完成，音频不发出任何网络请求，日志不出现 `REMOTE_ASR_*` 事件

### Requirement: 开启远程语音服务前必须显示云端传输警告

用户打开「远程语音服务」开关时，应用 SHALL 先弹出警告对话框，说明「开启后录音音频会发送到你填写的服务接口，不再使用本机模型识别」；用户点「确认」后设置 SHALL 生效，点「取消」后开关 SHALL 保持关闭。关闭开关 SHALL NOT 弹出警告。

#### Scenario: 确认警告后生效

- **WHEN** 用户打开「远程语音服务」开关并在警告对话框点「确认」
- **THEN** 开关保持开启，设置被保存

#### Scenario: 取消警告保持关闭

- **WHEN** 用户打开「远程语音服务」开关但在警告对话框点「取消」
- **THEN** 开关回到关闭状态，设置不被保存

#### Scenario: 关闭开关无警告

- **WHEN** 远程语音服务处于开启状态，用户关闭开关
- **THEN** 开关直接变为关闭，不弹出任何对话框

### Requirement: 开启后本地不加载模型、不做本地推理

远程语音服务开启后，输入法服务 SHALL NOT 初始化、预热或加载任何本地 ASR 模型，SHALL NOT 发出 `MODEL_INIT_*`、`WARM_START` 日志事件，SHALL NOT 生成本地识别文本。录音起止、麦克风权限、音量波形渲染 SHALL 与本地识别一致。远程语音服务开启 SHALL NOT 自动回退到本地模型。

#### Scenario: 开启后面板打开不加载模型

- **WHEN** 远程语音服务开关处于开启状态，用户打开输入法面板
- **THEN** 日志不出现 `MODEL_INIT_*` 与 `WARM_START`，出现 `REMOTE_ASR_ENABLED host=<host>:<port>`

#### Scenario: 开启后录音不产生本地识别

- **WHEN** 远程语音服务开启后用户录音并停止
- **THEN** 日志不出现本地模型加载或本地解码事件，音频通过网络发往服务地址（见 `REMOTE_ASR_REQUEST`）

### Requirement: 音频上传云端接口并回填文本

远程语音服务开启时，录音停止后应用 SHALL 把本段录音编码为 WAV（PCM16、16 kHz、单声道），以 `multipart/form-data` 字段 `file` 发送到 `{base}/v1/audio/transcriptions`；访问令牌非空时 SHALL 附 `Authorization: Bearer <token>` 请求头。应用 SHALL 解析响应 JSON 的 `text` 字段并原样提交到当前输入框；标点、大小写与替换规则由服务端按其自身设置处理。单次请求音频 SHALL 上限 10 MB，超时 SHALL 为 30 秒；音频 SHALL 只在内存中处理，不写入文件。

#### Scenario: 正常识别回填

- **WHEN** 服务地址与令牌配置正确，用户录音「你好世界」后停止
- **THEN** 应用收到 200 响应，日志出现 `REMOTE_ASR_REQUEST bytes=<n>` 与 `REMOTE_ASR_DONE http=200 ms=<ms>`，当前输入框出现服务端返回的文本

#### Scenario: 音频超过大小上限

- **WHEN** 单段录音编码后的 WAV 超过 10 MB
- **THEN** 应用不发送请求，状态行提示音频超出上限，日志出现 `REMOTE_ASR_FAILED reason=audio_too_large`，输入框不出现文本

#### Scenario: 请求超时

- **WHEN** 服务端 30 秒内未返回响应
- **THEN** 状态行提示请求超时，日志出现 `REMOTE_ASR_FAILED reason=timeout`，输入框不出现文本，应用不崩溃

### Requirement: 远程识别失败提示且不回退

远程识别请求失败（401、413、415、5xx、网络不可达、超时、地址非法、响应格式错误）时，应用 SHALL 在状态行提示错误原因，SHALL NOT 把任何文本提交到输入框，SHALL NOT 自动回退到本地模型识别，SHALL NOT 崩溃。失败后用户 SHALL 可以再次录音重试。

#### Scenario: 服务端返回 401

- **WHEN** 访问令牌与服务端不匹配
- **THEN** 状态行提示鉴权失败，日志出现 `REMOTE_ASR_FAILED reason=auth_rejected`（`http=401`），输入框不出现文本

#### Scenario: 服务端返回 413

- **WHEN** 服务端拒绝超限请求并返回 413
- **THEN** 状态行提示服务端拒绝音频大小，日志出现 `REMOTE_ASR_FAILED reason=server_rejected`，输入框不出现文本

#### Scenario: 地址非法

- **WHEN** 服务地址不是合法的 http(s) URL
- **THEN** 状态行提示服务地址无效，日志出现 `REMOTE_ASR_FAILED reason=invalid_url`，应用不崩溃

### Requirement: 日志不包含音频与转写内容

远程语音服务的日志事件 SHALL 只包含操作元数据：`REMOTE_ASR_ENABLED host=<host>:<port>`、`REMOTE_ASR_REQUEST bytes=<n>`、`REMOTE_ASR_DONE http=<code> ms=<ms>`、`REMOTE_ASR_FAILED reason=<reason>`。日志 SHALL NOT 包含音频内容、音频字节数据或转写文本。

#### Scenario: 日志内容审计

- **WHEN** 远程语音服务开启并完成一次识别
- **THEN** 日志中的 `REMOTE_ASR_*` 事件只含 host、字节数、HTTP 状态码、耗时或失败原因，不含音频样本与文本内容
