# Proposal

## Why

这台 Windows 电脑（i7-12700H、32GB 内存、带麦克风阵列）需要系统级语音输入。手机端（小米 10S）提供本地 ASR HTTP 服务后，电脑侧用一个轻量托盘客户端即可复用手机上已选好的模型、标点、大小写与替换规则，不必在电脑上重复下载与维护模型。评估结论：值得做——硬件与网络条件具备（麦克风可用、Tailscale 到小米 10S 往返 14–29ms、手机端 5.59 秒音频识别约 0.6 秒、Python 3.12 与 uv 已安装），客户端代码量约 500 行，风险可控。

## What Changes

- 在仓库新增 `pc/voice-input/`（Python 3.12 + uv 管理）Windows 托盘应用。
- 全局热键（默认 `Ctrl+Alt+Space`，可配置）切换开始/停止录音；用 `sounddevice` 采集默认麦克风，16kHz 单声道 16-bit PCM，内存中生成 WAV。
- 调用 `POST {server_url}/v1/audio/transcriptions`（multipart `file` 字段，`Authorization: Bearer <token>`），解析 `{"text": "..."}`；启动时调用 `GET /health` 探测服务。
- 把识别文本输入到当前焦点窗口：主路径 `SendInput` Unicode 逐字输入，失败时回退剪贴板粘贴（保存并恢复原剪贴板）。
- 托盘图标显示空闲/录音/识别中/错误状态，右键菜单提供状态、打开配置、打开日志、退出；出错时发桌面通知（未配置 token、服务离线、401、超时）。
- 配置文件 `%APPDATA%\fcitx5-voice-pc\config.json`：`server_url`（默认 `http://100.64.0.8:8765`）、`token`、`hotkey`、`input_device`、`insert_mode`、`timeout_sec`；首次运行提供设置窗口或命令行参数。
- 日志写 `%LOCALAPPDATA%\fcitx5-voice-pc\logs\`，只记录时间、状态、耗时与字符数，不记录音频与完整转写文本。
- 新增 `pc/voice-input/README.md`：安装、运行、热键、配置与故障排查（Tailscale、手机息屏/充电/电池白名单、管理员权限、防火墙）。

## Impact

- 新增 `pc/voice-input/` 目录与文档，不改动 Android 应用代码。
- 依赖变更 `phone-asr-http-server`：手机端需先提供本地 ASR HTTP 服务。
- 隐私边界：语音音频仅在用户按下热键后经 tailnet 发往自己的手机，不经过第三方服务器。
