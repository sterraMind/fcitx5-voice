# Proposal

## Why

用户决定把语音输入法独立成新项目：新仓库、新名字、新 Logo，不复用上游 `stormrise/fcitx5-sensevoice` 的旧代码；同时把 Rust 核心提上日程。本变更只做规划与决策记录，实际代码迁移在新仓库进行。

## What Changes

- 命名：候选「声迹 / shengji / VoiceTrace」「拾语 / shiyu」「说字 / shuoshi」，待用户确认（见 `内部规划记录（不入库）` §6）。
- Logo：三个 SVG 候选在 `内部设计稿（不入库）`，待用户选定。
- 仓库：新建独立仓库，代码从当前仓库迁移但**重写**模块边界；保留 `LICENSE`、`NOTICE`、`THIRD_PARTY_NOTICES.md` 与模型许可证声明（上游归属不可省略）；新写代码许可待用户定（建议 Apache-2.0 或 MIT）。
- Rust 核心：新增 Rust crate 封装 sherpa-onnx C API（音频前处理、VAD、识别编排），Kotlin 保留输入法服务与界面；`sherpa-rs`（crates.io，维护度一般）仅作参考，不作主依赖。
- 迁移顺序：先冻结当前仓库功能（v0.4.x），新仓库搭骨架 → 迁移模型管理与推理核心（Rust）→ 迁移输入法会话与界面 → 双端基准回归。

## Impact

- 新增文档与规划产物；不影响当前仓库功能代码。
- 当前仓库在迁移完成前继续作为开发主线（bug 修复、P0/P1 需求）。