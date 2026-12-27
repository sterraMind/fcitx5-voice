# Spec Delta

## ADDED Requirements

### Requirement: 全局热键语音输入

客户端 SHALL 注册系统级全局热键（默认 `Ctrl+Alt+Space`，可在配置中修改），按下后开始录音，再次按下停止录音并上传识别。录音期间 SHALL 在托盘图标与通知中显示录音状态。

#### Scenario: 开始与停止录音
- **WHEN** 用户按下全局热键
- **THEN** 客户端开始采集麦克风并在托盘显示录音状态；再次按下后停止采集并上传音频

#### Scenario: 录音过长
- **WHEN** 单次录音超过配置的上限（默认 60 秒）
- **THEN** 客户端自动停止录音并上传，不崩溃

### Requirement: 配置与服务器连接

客户端 SHALL 从 `%APPDATA%\fcitx5-voice-pc\config.json` 读取配置，缺少配置时 SHALL 引导用户填写服务器地址与 Bearer token。客户端 SHALL 调用 `GET {server_url}/health` 探测服务，并调用 `POST {server_url}/v1/audio/transcriptions` 以 multipart `file` 字段上传 16kHz 单声道 16-bit PCM WAV，携带 `Authorization: Bearer <token>`。

#### Scenario: 正常识别
- **WHEN** 手机服务在线且 token 正确
- **THEN** 客户端上传音频后收到 200 与 JSON `text`，并把 `text` 输入到当前焦点窗口

#### Scenario: 服务不可达或鉴权失败
- **WHEN** 请求超时、连接失败或返回 401
- **THEN** 客户端显示明确错误通知（服务离线/超时/token 无效），不输入任何文本，保持运行

### Requirement: 文本输入到焦点窗口

客户端 SHALL 将识别文本输入到当前获得焦点的窗口：默认使用 Windows `SendInput` Unicode 逐字输入；当目标窗口拒绝合成输入或配置为剪贴板模式时，SHALL 使用剪贴板粘贴并恢复原剪贴板内容。

#### Scenario: 输入中文文本
- **WHEN** 识别结果包含中文与标点
- **THEN** 文本被完整输入到焦点窗口，不丢失字符、不破坏原剪贴板

### Requirement: 状态反馈与隐私

托盘菜单 SHALL 提供状态显示、打开配置、打开日志与退出；日志 SHALL NOT 记录音频内容与完整转写文本，仅记录时间、状态、耗时与字符数。

#### Scenario: 查看日志
- **WHEN** 用户打开日志文件
- **THEN** 日志包含请求耗时、状态与字符数，不包含音频字节与识别文本全文
