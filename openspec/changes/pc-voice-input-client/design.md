# Design

## Context

本机（`dell`，Tailscale `100.64.0.6`）为 Windows 11 专业工作站版 build 26300，i7-12700H，32GB 内存，RTX 3070 Ti 8GB；系统已装 Python 3.12（scoop）、uv 0.13.10、ffmpeg、node、dotnet。系统枚举到多个音频输入设备：Intel 智音技术麦克风阵列、Realtek 麦克风、USB 音频设备、UU 远程虚拟音频设备、Steam Streaming Microphone。`tailscale ping 100.64.0.8`（mi10s）经 headscale DERP 往返 14–29ms（偶发 228ms）。手机端（小米 10S，Android 13）已安装本项目 v0.4.1，SenseVoice 2024-07-17 INT8 自测 5.59 秒音频总耗时约 632ms；手机端 HTTP 服务由变更 `phone-asr-http-server` 提供。

## Goals / Non-Goals

**Goals:**
- 在 Windows 上提供系统级热键语音输入，复用手机端本地 ASR 服务。
- 配置简单、失败可诊断、默认不落盘音频与完整转写文本。
- 代码量小、易维护，不引入大型框架。

**Non-Goals:**
- 不实现本地 PC 模型推理（后续可通过可配置 `server_url` 指向本地服务扩展）。
- 不做流式识别、不做账号/多用户、不做跨平台（macOS/Linux）首版适配。
- 不修改手机端协议之外的服务端行为。

## Decisions

### 决策 1：Python 3.12 + uv，代码放 `pc/voice-input/`

使用 Python 3.12（本机已装）与 uv 管理依赖，目录 `pc/voice-input/`，包名 `voice_input`。依赖保持最少：`sounddevice`（PortAudio 采集）、`pystray` + `Pillow`（托盘与图标）、`pynput`（全局热键与剪贴板回退的 Ctrl+V）、`pyperclip`（剪贴板读写）、`requests`（HTTP 上传与健康检查）。HTTP 客户端单独封装在 `client.py`，便于用本地 mock HTTP 服务器做单测。

备选方案：Electron/Tauri 或 AutoHotkey。AutoHotkey 本机未安装且音频与 HTTP 逻辑弱；Electron/Tauri 体积与构建成本高。Python 方案最快落地且便于测试。

### 决策 2：录音与上传格式

`sounddevice.InputStream` 以 16000Hz、单声道、int16 打开默认输入设备（可在配置指定设备名子串），录音数据在内存中累积，达到上限（默认 60 秒）自动停止。停止后用标准库 `wave` 在 `io.BytesIO` 中生成 16-bit PCM WAV，作为 multipart `file` 字段上传到 `{server_url}/v1/audio/transcriptions`，同时附带 `model`（可空）、`language`（可空）与 `response_format=json`。请求头带 `Authorization: Bearer <token>`；超时 `timeout_sec`（默认 30 秒），连接失败重试 1 次。

### 决策 3：热键与状态

用 `pynput.keyboard.GlobalHotKeys` 注册热键（默认 `<ctrl>+<alt>+<space>`，配置可改）；采用 toggle 模式（按一次开始、再按一次停止），避免按住说话与系统快捷键冲突。状态机：`idle → recording → processing → idle`；托盘图标用颜色区分（灰/红/蓝），右键菜单包含状态文本、打开配置、打开日志、退出。处理期间再次按热键忽略并提示。

### 决策 4：文本输入

主路径用 `ctypes` 调用 `user32.SendInput`，以 `KEYEVENTF_UNICODE` 逐 UTF-16 码元发送（对代理对拆成两个码元），每字符间隔约 1ms，避免部分应用吞字。若配置 `insert_mode=clipboard` 或检测到输入失败（无法可靠检测时由用户配置切换），则用 `pyperclip.copy(text)` 后发送 `Ctrl+V`，随后恢复原剪贴板内容。对以管理员权限运行的窗口，客户端需以管理员身份启动，README 中说明。

### 决策 5：配置、日志与隐私

配置保存在 `%APPDATA%\fcitx5-voice-pc\config.json`，字段：`server_url`、`token`、`hotkey`、`input_device`、`insert_mode`（`unicode`/`clipboard`）、`timeout_sec`、`max_record_seconds`。首次运行缺少配置时弹出 tkinter 设置窗口（服务器地址、token、热键），也支持命令行参数 `--server`、`--token` 直接写入。日志写 `%LOCALAPPDATA%\fcitx5-voice-pc\logs\voice-input.log`（滚动 1MB），仅记录时间、状态变化、请求耗时、返回字符数、错误类型，不记录音频与识别文本。

## Risks / Trade-offs

- Tailscale 中继延迟波动（14–228ms）：识别总延迟主要仍是手机推理约 0.6 秒，可接受；若延迟过高可提示检查 tailnet 连接。
- 手机息屏/省电策略导致服务不可达：客户端在 `/health` 探测失败时明确提示，README 列出手机端电池优化白名单与充电建议。
- 管理员窗口无法接收 `SendInput`：README 说明以管理员运行客户端；剪贴板模式作为兜底。
- 部分应用（游戏、远程桌面）屏蔽合成输入：属于平台限制，文档说明。
- 隐私：音频仅在用户主动录音时经 tailnet 发往自己的手机，不经过第三方；日志不记录音频与文本。

## Open Questions

- 是否需要在客户端内置本地 ASR 后端（将 `server_url` 指向本机服务）作为后续变更。
