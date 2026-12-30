# Proposal

## Status

2026-12-30 用户决定暂缓本升级，不合入 `v2.0.4`：小米 10S 实测 `v2.0.4` 选择 NNAPI provider 会挂起（APP_SCOUT_HANG ANR）。机制（差异调研确认）：v1.13.8 的预编译 AAR 在编译期判断 `__ANDROID_API__`，NNAPI 实际总是回退 CPU；v2.0.4 的 PR #4415 改为运行时检查 `ro.build.version.sdk` 后真正启用 NNAPI，才暴露挂起问题（#4431 给 NNAPI 传 flags）。上游相关 issue #2448/#3611/#958 仍 OPEN，v2.0.4 之后无修复版本。升级也没有改善重复识别的内存增长（两版 ONNX Runtime 完全相同，都在 ~500 MB）。等上游发布包含 NNAPI 修复的版本后再启动本变更，期间保持 v1.13.8；v2.0.4 可作为「provider 锁 cpu」的备选。v1.13.8 → v2.0.4 差异清单见内部文档 `docs/internal/research/sherpa-onnx-1138-to-204-diff.md`（不提交）。模型内存问题改由 `model-residency-setting` 处理。

## Why

上游 sherpa-onnx 已从本项目使用的 `v1.13.8` 推进到 `v2.0.4`（2026-12-09 发布）。升级调研（见 `docs/internal/research/` 升级影响记录）确认：v1.13.8 到 v2.0.4 之间没有已知的、要求本项目改代码的破坏性 API 变更，且 v2.0.2 起 Java/Kotlin 绑定暴露 QNN 配置并增加 QNN HTP 性能模式（直接影响一加 13 的 QNN 实测计划）、修复 VAD `Flush` 尾部丢样本问题；v2.0.4 增加 AssetManager 加载 VAD/标点配置的校验。用户决策：确认无阻塞问题后升级（2026-12-30 更新：升级暂缓，见 Status）。

## What Changes

- 依赖 `com.github.k2-fsa.sherpa-onnx:sherpa-onnx`（JitPack）从 `v1.13.8` 升到 `v2.0.4`。
- 修复升级引入的编译问题（预期很少）。
- 回归验证：构建与单测、真机识别/标点/VAD 行为对比、重复推理内存检查（issue #3979）、损坏模型异常处理（issue #3987）、QNN 回退路径。

## Impact

- 一行依赖版本变更加回归验证。
- 风险：JitPack 对 v2.0.4 的构建可用性；AAR 内 ONNX Runtime 版本变化（未核实，需解包确认）；内存与异常行为需真机确认。
