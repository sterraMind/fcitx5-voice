# Tasks

- [x] 1. 新增 `PcmWav.kt`（解析 16-bit PCM WAV、单声道提取、重采样到 16kHz），从 `ModelSelfTestActivity` 复用并补单元测试（合法 WAV、立体声、非 16k、非法文件）。验证：`:app:testDebugUnitTest`。
- [x] 2. `app/build.gradle.kts` 引入 Ktor Server 3.6.x（`ktor-server-core`、`ktor-server-cio`、`ktor-server-websockets`，测试用 `ktor-server-test-host` 或直接开本地端口），跑一次 `:app:compileDebugKotlin` 确认与 AGP 9.4.1 内置 Kotlin 兼容；不兼容则降 3.4.x 并记录；记录 APK 体积增量到 `docs/internal/`。
- [x] 3. 新增 `AsrHttpServer.kt`（Ktor `embeddedServer(CIO, ...)`）：`GET /health`、`POST /v1/audio/transcriptions`（multipart `file` 字段 + 原始 `audio/wav`），Bearer token 校验、请求体上限 50MB、400/401/413/415/500 错误响应；单元测试覆盖路由、鉴权、multipart 提取。
- [x] 4. 流式通道 `webSocket("/v1/audio/stream")`：二进制 PCM16 帧拼接、`{"type":"end"}` 结束、VAD 分段识别后推送 `partial`/`final`、握手鉴权 401、并发会话 `busy`、非法音频 `invalid_audio`；限单段总时长。单元测试覆盖协议解析与事件序列（识别器用假实现替代）。
- [x] 5. 新增 `AsrServerService.kt` 并在 `AndroidManifest.xml` 声明前台服务（`foregroundServiceType="specialUse"`）与 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS` 权限；实现通知（带停止 action）、引擎初始化与设置变化重载、单线程串行识别、停止时释放资源，并接入 `model-residency-setting` 的 `EngineResidency`（`acquire("server")`/`release("server")`）。验证：编译通过 + 真机通知显示。（2026-12-31 合并 `native-heap-purge` 后补全停止路径：`AsrServerService.releaseEnginesAndPurge()` 经 `AsrServerRelease` 释放引擎并归还本地内存，单测 `AsrServerReleaseTest` 通过，`:app:testDebugUnitTest` 143 项全部通过。）
- [x] 6. 设置页新增「本地 ASR 服务」分区：开关（默认关闭）、端口输入（默认 8765）、Token 显示与复制、监听地址显示、通知权限请求与电池优化提示；四语言 strings 同步（`LocaleResourcesTest` 通过）。验证：`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug`。
- [x] 7. 更新隐私政策与文档：`app/src/main/assets/legal/privacy_policy.txt`、`PRIVACY.md`、`README.md`、`README.zh-CN.md`、`docs/architecture.md`，说明服务默认关闭、音频仅在内存解码不落盘。
- [ ] 8. 真机验证（小米 10S `100.64.0.8:5555`）：开启服务后用 PC `curl` 访问 `http://100.64.0.8:8765/health` 与 `/v1/audio/transcriptions` 上传 `zh.wav`，核对无 token 返回 401、带 token 返回文本、息屏后仍可访问、通知停止按钮有效；再用 WebSocket 客户端（如 `websocat` 或仓库内测试脚本）验证一段两段语音的 `partial`/`final` 序列与 `busy` 错误；记录命令与日志到 `docs/internal/`。
- [ ] 9. 测试机 B（一加 13 `100.64.0.10:5555`）仅安装验证。
- [x] 10. 运行 `./gradlew --no-daemon test lintDebug assembleDebug` 通过。
- [ ] 11. 设置页开关与真实状态一致：通知栏「停止服务」会把设置写成关闭；此后无论设置页在后台（之后经历 onPause）还是就在通知栏下方（通知栏收起后窗口重新获得焦点），开关都同步为关闭，过期的开启状态不得写回偏好；应用进程被结束后设置里残留的「已启用」，在再次打开设置页时清除为关闭且不自动启动服务。验证：`SettingsActivity.syncAsrServerSwitch` / `asrServerSwitchIsStale`；真机上「开启 → 退到后台 → 通知栏停止 → 回到设置页」、「开启 → 设置页在通知栏下方 → 通知栏停止 → 收起通知栏」与「强行停止应用 → 打开设置页」三种流程核对开关、偏好与服务状态。
