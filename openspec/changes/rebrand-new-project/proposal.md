# Proposal

## Why

用户决定把语音输入法独立成新项目：新仓库、新名字「Voxstroke」、功能更全面、更新更快。旧仓库 `sterraMind/fcitx5-voice` 保留一段时间（bug 修复、稳定），新功能进入新仓库 `sterraMind/voxstroke`。本变更先做规划与决策记录，实际代码开发在新仓库进行。

## What Changes

- 命名：定名 **Voxstroke**，用户 2026-12-29 确认。第一轮中文名「声迹」核查后被放弃（App Store 中国区 5 个同名应用、GitHub 同领域项目 ShengJi）；英文候选 Voxtype、Saytype、Voxkey、Talkwrite、Spokewrite 等均已被占用；Voxstroke 在 App Store 美区/中国区与 GitHub 零同名。包名与 applicationId 定为 `io.github.sterramind.voxstroke`，不含 Fcitx5/SenseVoice 等商标词。
- 仓库：新仓库（public）已创建并重命名为 `sterraMind/voxstroke`，旧仓库全部分支与标签完整推送（含上游 `stormrise/fcitx5-sensevoice` 提交历史，保留 Apache-2.0 归属链）；main 已同步至 a1998d4。旧仓库 `sterraMind/fcitx5-voice` 并行保留，不归档。
- 许可：整体维持 Apache-2.0。版权分层——上游衍生文件（15 个 Kotlin 文件、12 个上游提交）版权归上游作者 Lingxiao Li，文件头声明保留；用户新写代码版权归用户，Apache-2.0 §4 允许给自己的修改加版权声明与不同条款。LICENSE/NOTICE/THIRD_PARTY_NOTICES.md 与模型许可声明（SenseVoice=FunASR Model License、Whisper=MIT、FunASR Nano=Apache-2.0、Silero=MIT、ONNX Runtime=MIT）全部保留。
- Logo：用户选定 `mic-lines`（麦克风轮廓，下方声波渐变为三行文字线，内部设计稿不入库）。
- Rust 核心：原计划新增 sherpa-ffi crate 封装 sherpa-onnx C API，列为可选项，不作为新仓库启动前提。
- 功能方向：从 OpenSpec backlog 优先推进 hotwords-memory-vocab、post-commit-correction、punctuation-output-policy、voice-panel-settings-entry、instant-model-switch，再考虑 PC 客户端与手机端 ASR 服务。

## Impact

- 新仓库已存在并可用；旧仓库在用户切换前继续作为开发主线。
- 本变更只更新规划文档，不影响两仓库现有代码。