# Proposal

## Why

用户希望把常见误识别（例如「OpenSpec」被识别成「open SpEC」）记住并自动修正，不必每次手动改。调研结论（见 `内部规划记录（不入库）` §3.1）：sherpa-onnx 的识别期热词只支持 transducer 系模型，SenseVoice 会静默忽略；但「事后替换」层对所有模型有效，且现有 `TextNormalizer.applyRules` 已有规则替换能力。

## What Changes

- 新增「记忆词库」设置页：用户可添加 `误识别 => 正确写法` 条目（支持批量粘贴），存储于 `SharedPreferences`/文件，随设置同步语义不变。
- 识别输出在标点与大小写处理之前先应用词库替换（与现有 `correction_rules` 合并为同一管线，旧入口保留兼容）。
- 可选增强（后续）：对支持热词的模型（FunASR Nano、Qwen3-ASR）在识别时传入热词；transducer 模型可启用 hotwords 文件。本轮不实现。

## Impact

- 新增 `MemoryLexicon.kt`（存储与匹配）、设置页 UI、`TextPostProcessor` 管线顺序调整、四语言 strings。