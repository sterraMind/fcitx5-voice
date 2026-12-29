# Tasks

- [x] 1. 用户确认名称与仓库策略（2026-12-29）：名称「声迹」（shengji / VoiceTrace，沿用调研推荐）；仓库 public；旧仓库 `sterraMind/fcitx5-voice` 并行保留不归档；许可维持 Apache-2.0（上游归属保留，新代码可加用户自己的版权声明）。Logo 三候选仍待用户选定。
- [x] 2. 创建新仓库 `sterraMind/shengji-voice`（public），全量推送旧仓库所有分支与标签（含上游归属历史）；LICENSE/NOTICE/THIRD_PARTY_NOTICES 随仓库带过去；main 已同步至 a1998d4。
- [ ] 3. 新仓库品牌落地：应用显示名改「声迹」、包名与 applicationId 改新命名（建议 `im.shengji.voice`）、Logo 三候选选定并替换启动图标、README/隐私说明更新名称与归属。
- [ ] 4. 新仓库功能推进（按优先级）：hotwords-memory-vocab → post-commit-correction → punctuation-output-policy → voice-panel-settings-entry → instant-model-switch。
- [ ] 5. （可选）Rust 核心 sherpa-ffi crate：封装 sherpa-onnx C API（推理编排、VAD、音频前处理），双端基准回归（测试机 A + 测试机 B）。
- [ ] 6. 发布新版本并更新 README / 隐私说明中的名称与归属。