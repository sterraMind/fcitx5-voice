# Tasks

- [ ] 1. 新增 `PcmWav.kt`（解析 16-bit PCM WAV、单声道提取、重采样到 16kHz），从 `ModelSelfTestActivity` 复用并补单元测试（合法 WAV、立体声、非 16k、非法文件）。验证：`:app:testDebugUnitTest`。
- [ ] 2. 新增 `AsrHttpServer.kt`：`ServerSocket` 最小 HTTP 服务，支持 `GET /health`、`POST /v1/audio/transcriptions`（multipart `file` 字段 + 原始 `audio/wav`），Bearer token 校验、请求体上限 50MB、400/401/413/415/500 错误响应；单元测试覆盖请求解析、鉴权、multipart 提取。验证：`:app:testDebugUnitTest`。
- [ ] 3. 新增 `AsrServerService.kt` 并在 `AndroidManifest.xml` 声明前台服务（`foregroundServiceType="specialUse"`）与 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS` 权限；实现通知（带停止 action）、引擎初始化与设置变化重载、单线程串行识别、停止时释放资源。验证：编译通过 + 真机通知显示。
- [ ] 4. 设置页新增「本地 ASR 服务」分区：开关（默认关闭）、端口输入（默认 8765）、Token 显示与复制、监听地址显示、通知权限请求与电池优化提示；四语言 strings 同步（`LocaleResourcesTest` 通过）。验证：`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug`。
- [ ] 5. 更新隐私政策与文档：`app/src/main/assets/legal/privacy_policy.txt`、`PRIVACY.md`、`README.md`、`README.zh-CN.md`、`docs/architecture.md`，说明服务默认关闭、音频仅在内存解码不落盘。
- [ ] 6. 真机验证（小米 10S `100.64.0.8:5555`）：开启服务后用 PC `curl` 访问 `http://100.64.0.8:8765/health` 与 `/v1/audio/transcriptions` 上传 `zh.wav`，核对无 token 返回 401、带 token 返回文本、息屏后仍可访问、通知停止按钮有效；记录命令与日志到 `docs/internal/`。
- [ ] 7. 测试机 B（一加 13 `100.64.0.10:5555`）仅安装验证。
- [ ] 8. 运行 `./gradlew --no-daemon test lintDebug assembleDebug` 通过。
