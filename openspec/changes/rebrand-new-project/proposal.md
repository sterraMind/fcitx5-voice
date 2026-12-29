# Proposal

## Why

用户决定把语音输入法独立成新项目：新仓库、新名字「声迹」、功能更全面、更新更快。旧仓库 `sterraMind/fcitx5-voice` 保留一段时间（bug 修复、稳定），新功能进入新仓库 `sterraMind/shengji-voice`。本变更只做规划与决策记录，实际代码开发在新仓库进行。

## What Changes

- 命名：确定「声迹」（拼音 shengji，英文展示名 VoiceTrace），取自内部规划记录 §6 三候选中调研推荐项；用户 2026-12-29 确认。包名与 applicationId 待定（建议 `im.shengji.voice` 形式），避免 Fcitx5/SenseVoice 等商标词。
- 仓库：`sterraMind/shengji-voice` 已创建（public），旧仓库全部分支与标签完整推送（含上游 `stormrise/fcitx5-sensevoice` 提交历史，保留 Apache-2.0 归属链）；main 已同步至 a1998d4。旧仓库 `sterraMind/fcitx5-voice` 并行保留，不归档。
- 许可：整体维持 Apache-2.0。版权分层——上游衍生文件（15 个 Kotlin 文件、12 个上游提交）版权归上游作者 Lingxiao Li，文件头声明保留；用户新写代码版权归用户，Apache-2.0 §4 允许给自己的修改加版权声明与不同条款。LICENSE/NOTICE/THIRD_PARTY_NOTICES.md 与模型许可声明（SenseVoice=FunASR Model License、Whisper=MIT、FunASR Nano=Apache-2.0、Silero=MIT、ONNX Runtime=MIT）全部保留。
- Logo：三候选（wave-bubble / mic-lines / wave-to-text，内部设计稿不入库），待用户选定。
- Rust 核心：原计划新增 sherpa-ffi crate 封装 sherpa-onnx C API，列为可选项，不作为新仓库启动前提。
- 功能方向：从 OpenSpec backlog 优先推进 hotwords-memory-vocab、post-commit-correction、punctuation-output-policy、voice-panel-settings-entry、instant-model-switch，再考虑 PC 客户端与手机端 ASR 服务。

## Impact

- 新仓库已存在并可用；旧仓库在用户切换前继续作为开发主线。
- 本变更只更新规划文档，不影响两仓库现有代码。