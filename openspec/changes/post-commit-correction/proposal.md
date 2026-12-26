# Proposal

## Why

用户希望实现微信式「事后纠错」：语音上屏之后仍可修正已输出的文字。调研结论（`内部规划记录（不入库）` §3.2）：微信输入法「语音转文字整理」是 AI 自动整理（标点/分段/重排），微信语音消息转文字给出可编辑预览；落到输入法技术上的可行机制是记录最近一次 `commitText` 的片段范围，用 `InputConnection.setComposingRegion` + `setComposingText` 替换该片段。

## What Changes

- 记录每个提交片段的 `(start, end, text)`（`InputConnection.getComposedText`/自跟踪偏移）。
- 语音面板增加「修正上一句」入口（或与长按麦克风组合）：把最后一个已提交片段置于 composing 状态，用户可直接编辑或用词库/整理规则替换后定稿。
- 边界处理：宿主输入框失焦、用户已插入新文字、片段越界时放弃修正并提示；与「实时回显」（setComposingText 上屏）共用 composing 状态机。

## Impact

- `VoiceInputMethodService.kt` 提交逻辑与片段跟踪、`input_view.xml` 增加修正入口、四语言 strings。
- 行为变化：识别流程从「直接 commit」变为「composing 预览 → 定稿/修正」。