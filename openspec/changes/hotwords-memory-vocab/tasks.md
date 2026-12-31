# Tasks

- [x] 1. 调研确认：sherpa-onnx 热词仅 transducer/nemo_transducer 支持（官方文档），SenseVoice 忽略热词；记录到 `docs/internal/research/`。
- [x] 2. `MemoryLexicon` 存储与匹配实现（最长匹配优先、大小写策略可配）；与 `correction_rules` 合并管线。验证：单测。
- [x] 3. 设置页「记忆词库」编辑界面（列表 + 增删改 + 批量导入）。验证：手动操作截图。
- [x] 4. 单测：误识别→修正、边界（空表、重复、冲突优先级）。
- [x] 5. 测试机 A 验证：添加「open SpEC=>OpenSpec」后识别输出自动修正；截图入 `docs/internal/`。（2026-12-31 小米 10S 通过；替换区分大小写，实际添加的规则是 `Open spec=>OpenSpec`，证据在 `docs/internal/verification/mi10s-2026-12-31/`）
- [ ] 6. 测试机 B 仅安装验证。
- [x] 7. `gradlew --no-daemon test lintDebug assembleDebug` 通过。
- [ ] 8. （可选后续，不在本轮）对 FunASR Nano/Qwen3 传热词参数；transducer 模型 hotwords 文件方案评估。
