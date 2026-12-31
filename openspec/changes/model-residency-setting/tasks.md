# Tasks

- [x] 1. 新增 `ModelResidency` 枚举（`resident`/`immediate`/`5m`/`30m`）与 `AppSettings` 持久化字段（默认 `resident`），并在 `docs/internal/` 记录取值与含义。验证：`:app:testDebugUnitTest` 增加默认值与解析用例。（2026-12-31 复核：枚举在 `AppSettings.kt:134`，`ModelResidencyTest.kt` 5 个用例。）
- [x] 2. 新增 `EngineResidency`（`acquire`/`release`/单一定时器/可注入 `scheduler` 与 `nowMillis`）与 `VoiceInputMethodService` 接线：`onFinishInputView`、`onWindowHidden`、开始录音 → 排程或取消排程；`asrEngine` 置空与 `engineCache.release()` 走 `asrExecutor`。验证：`:app:testDebugUnitTest` 覆盖排程、取消、识别中不释放、档位切换。（2026-12-31 复核：`EngineResidencyTest.kt` 10 个用例。）
- [x] 3. 设置页新增「模型驻留」选项与四语言 strings（`values`（英文）、`values-zh`、`values-ja`、`values-ko`），说明「非常驻档位下，释放后的首次识别需要重新加载模型，首字延迟变长」。验证：`LocaleResourcesTest`。（2026-12-31 复核：values、values-zh、values-ja、values-ko 各 7 条驻留相关字符串。）
- [ ] 4. ASR 服务端（`phone-asr-http-server` 实现后）接入 `EngineResidency`：请求结束与请求开始 acquire/release，服务停止直接 `engineCache.release()`；单元测试覆盖档位与 acquire/release 顺序。
- [ ] 5. 小米 10S（`100.64.0.8:5555`）实测并记录到 `docs/internal/`：常驻档与「收起面板后立即释放」档各测一次——加载前 PSS、识别后 PSS、空闲到期后 PSS、释放后再次识别的首字延迟与加载耗时；同时记录是否回落到识别前水平。
- [ ] 6. 一加 13（`100.64.0.10:5555`）安装验证：档位切换后行为一致，无 ANR/崩溃。
- [x] 7. 可选实验（与档位行为解耦）：评估通过 provider 配置文件关闭 ONNX Runtime CPU memory arena（`provider="cpu:/path/to/config"` + `EnableCpuMemArena=0`，sherpa-onnx v1.13.8 的 `session.cc` 支持）对常驻内存与单轮耗时的影响，结论写入 `docs/internal/`；不做进默认行为。（2026-12-31 已完成：`docs/internal/research/native-heap-purge-mi10s.md` 实验四，10 轮/组；关闭 arena 或 mem pattern 只能压低增长幅度，释放后仍留下 320–420 MB，不进默认行为。）
- [x] 8. `./gradlew --no-daemon test lintDebug assembleDebug` 通过，按 Conventional Commits 提交（`feat(voice): ...`）。（2026-12-31 复核：`test lintDebug assembleDebug` 退出码 0，单元测试 113 通过、0 失败，lint 0 错误；实现提交 385fad5。）
