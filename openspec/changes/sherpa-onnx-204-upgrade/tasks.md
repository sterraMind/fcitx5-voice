# Tasks

> 2026-12-30：本变更暂缓（见 `proposal.md` Status）。任务 1–4 在实验分支 `feat/sherpa-onnx-204` 的提交 `836b0bd` 上做完并有小米 10S 实测记录，因 NNAPI 退化未合入 `main`，这里保持未勾选。

- [ ] 1. 把 `app/build.gradle.kts` 的 sherpa-onnx 依赖从 `v1.13.8` 改为 `v2.0.4`，跑 `:app:assembleDebug` 确认 JitPack 能解析该版本；解包 AAR，记录其中 ONNX Runtime 版本与原生库清单（写入 `docs/internal/`）。验证：构建通过 + 记录文件存在。
- [ ] 2. 修复升级引入的编译错误（预期：无或少量），跑 `:app:testDebugUnitTest` 全绿。
- [ ] 3. 安装小米 10S（`100.64.0.8:5555`）：跑识别、标点、VAD 回归对比（短/长句、静音、尾部不足一个 VAD 窗口、连续多轮），记录首字延迟、实时率、峰值内存、温升；对比升级前基线。
- [ ] 4. 重复识别 10 轮观察内存是否持续增长（对应上游 issue #3979）；用损坏/不完整的模型文件验证异常被应用捕获、进程不退出（对应 issue #3987）。记录到 `docs/internal/`。
- [ ] 5. 一加 13（`100.64.0.10:5555`）安装验证 + QNN 回退路径验证（无 QNN context binary 时 CPU 回退不崩溃；有 QNN 模型包时按实测计划执行）。
- [ ] 6. 全量 `./gradlew --no-daemon test lintDebug assembleDebug`，提交并报告验证证据。
