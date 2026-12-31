# voice-input（Windows 托盘语音输入客户端）

复用手机端本地 ASR HTTP 服务（见 OpenSpec 变更 `phone-asr-http-server`）的 Windows 托盘客户端：
全局热键开始/停止录音，音频经 tailnet 上传到自己的手机完成识别，识别文本直接输入到当前焦点窗口。
语音不经过任何第三方服务器。

## 安装

要求：Windows 10/11、Python 3.12、[uv](https://docs.astral.sh/uv/)。

```powershell
cd pc\voice-input
uv sync
```

## 运行

```powershell
# 交互式首次配置（弹出设置窗口）
uv run voice-input

# 或用命令行参数直接写入配置
uv run voice-input --server http://100.64.0.8:8765 --token <你的token>

# 等价入口
uv run python -m voice_input
```

启动后会注册全局热键并在托盘显示图标；首次运行缺少 token 时会自动弹出配置窗口。

## 热键

- 默认热键：`Ctrl+Alt+Space`（按一次开始录音，再按一次停止并识别）。
- 可在配置文件中修改 `hotkey` 字段，格式为 pynput 写法，例如 `<ctrl>+<alt>+<space>`、`<ctrl>+<shift>+v`。
- 录音达到上限（默认 60 秒）会自动停止并上传；识别期间再按热键会被忽略并提示。

## 配置

配置文件路径：`%APPDATA%\fcitx5-voice-pc\config.json`（首次保存时自动创建）。

| 字段 | 默认值 | 说明 |
| --- | --- | --- |
| `server_url` | `http://100.64.0.8:8765` | 手机端 ASR 服务地址（tailnet IP） |
| `token` | 空 | Bearer token，需与手机端一致 |
| `hotkey` | `<ctrl>+<alt>+<space>` | 全局热键（pynput 格式） |
| `input_device` | 空 | 输入设备名子串，留空用系统默认麦克风 |
| `insert_mode` | `unicode` | 文本输入方式：`unicode`（SendInput）或 `clipboard`（剪贴板粘贴） |
| `timeout_sec` | `30` | HTTP 请求超时（秒） |
| `max_record_seconds` | `60` | 单次录音上限（秒），到时自动停止 |

日志路径：`%LOCALAPPDATA%\fcitx5-voice-pc\logs\voice-input.log`（滚动 1MB）。
日志只记录时间、状态、请求耗时与字符数，不包含音频字节与完整转写文本。

## 故障排查

- **无法连接服务（offline）**：
  - 在 PC 上执行 `tailscale ping <手机tailnet IP>`，确认 tailnet 连通；
  - 确认手机端 ASR 服务已开启并处于监听状态；
  - 检查手机端防火墙/应用网络权限，确认端口（默认 8765）未被拦截。
- **请求超时（timeout）**：
  - 手机息屏后部分机型会暂停网络服务，请保持亮屏或在系统设置中关闭该应用的电池优化；
  - 将手机端应用加入电池优化白名单，录音时建议接通电源（充电）；
  - 若延迟仍高，可增大 `timeout_sec`。
- **token 无效（auth）**：核对 PC 与手机端配置的 token 是否一致，必要时重新生成。
- **文本没有输入到目标窗口**：
  - 目标窗口以管理员权限运行时，客户端也需以管理员身份启动（右键 → 以管理员身份运行），否则 `SendInput` 无法生效；
  - 部分应用（游戏、远程桌面）屏蔽合成输入，属平台限制，可在配置中改用 `insert_mode: clipboard`；
  - 剪贴板模式会临时占用剪贴板，输入完成后自动恢复原内容。
- **识别的麦克风不对**：本机存在多个输入设备（麦克风阵列、Realtek、USB、虚拟设备等）时，
  在配置中填写 `input_device`（设备名子串，如 `阵列` 或 `Realtek`）。

## 隐私

- 音频仅在你按下热键录音后，经 tailnet 发送给你自己的手机，不经过第三方服务器；音频不落盘。
- 日志不记录音频内容与完整转写文本，只记录时间、状态、耗时与字符数。

## 开发

```powershell
uv sync                      # 安装依赖（含 dev 组）
uv run pytest                # 运行单元测试
```
