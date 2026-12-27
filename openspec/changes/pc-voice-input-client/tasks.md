# Tasks

- [ ] 1. 脚手架 `pc/voice-input/`：`pyproject.toml`（uv 管理，依赖 sounddevice、pystray、Pillow、pynput、pyperclip、requests）、`voice_input/` 包结构、`config.py`（默认配置、读写 `%APPDATA%\fcitx5-voice-pc\config.json`、校验）与配置单元测试。
- [ ] 2. 实现 `audio.py`：16kHz 单声道 int16 录音缓冲与内存 WAV 生成（标准库 `wave`），单元测试覆盖 WAV 头与长度；`recorder.py` 用 `sounddevice.InputStream` 采集并在达到上限时自动停止。
- [ ] 3. 实现 `client.py`：`GET /health` 与 `POST /v1/audio/transcriptions`（multipart `file`、Bearer token、超时、错误分类），单元测试用本地 mock HTTP 服务器验证请求体、鉴权头与错误处理。
- [ ] 4. 实现 `inserter.py`：`SendInput` Unicode 主路径与 `pyperclip` + `Ctrl+V` 回退，单元测试 UTF-16 编码逻辑。
- [ ] 5. 实现 `app.py`：托盘图标与菜单（状态、打开配置、打开日志、退出）、`pynput` 全局热键、状态机（idle/recording/processing）、错误通知与脱敏日志。
- [ ] 6. 首次运行配置窗口（tkinter）与命令行参数 `--server`、`--token`；README `pc/voice-input/README.md` 写明安装、运行、热键、配置、故障排查（Tailscale、手机息屏/充电/电池白名单、管理员权限、防火墙）与隐私说明。
- [ ] 7. 联调验证（PC + 小米 10S）：手机开启本地 ASR 服务后，在 PC 上运行客户端，对记事本与 QQ 各说一句中文，核对输入文本、标点与剪贴板未被破坏；记录命令、日志与截图到 `docs/internal/`。
- [ ] 8. 运行 `uv run pytest`（或等价测试命令）通过；运行 `openspec validate pc-voice-input-client` 通过。
