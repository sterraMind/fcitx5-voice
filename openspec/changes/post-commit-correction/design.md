# Design

## 片段跟踪

- 每次 `commitText(text, n)` 后记录 `CommittedSegment(text, startOffset)`；`startOffset` 通过 `InputConnection` 的 `getTextBeforeCursor`/自维护计数推算，并在每次 `onStartInput`/`onFinishInput` 重置。
- 修正时：`setComposedText` 替换需要 `setComposingRegion(start, end)`；end 由累计提交长度推算。

## 修正入口交互（最小版）

1. 语音面板出现「修正」按钮（仅在存在已提交片段时可用）。
2. 点击后把最后一片段置为 composing，光标置于片段末；用户可像普通编辑一样修改，点「完成」`finishComposingEditing` 定稿。
3. 进阶（后续）：接入记忆词库/整理规则对片段做一键整理。

## 失败回退

- `setComposingRegion` 返回 false 或范围越界 → 提示「无法修正，请直接在输入框编辑」。
- 宿主无输入框焦点 → 按钮禁用。