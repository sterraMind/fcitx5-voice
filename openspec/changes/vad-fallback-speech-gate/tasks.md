# Tasks

- [x] 1. `SherpaAsrEngine.finish()`：回退判定加入 `stats.speechFrameCount >= FALLBACK_MIN_SPEECH_FRAMES`；`shouldDecodeFullRecording` 增加 `speechFrameCount` 参数；日志区分 `VAD_FALLBACK samples=… speechFrames=…` 与 `VAD_SILENT samples=… speechFrames=… maxProbability=…`。
- [x] 2. 单测（`VoiceBehaviorTest`）：语音帧 0 不识别；1 帧不识别；2 帧识别；已切出语音段不回退；空缓冲不识别。验证：`:app:testDebugUnitTest`。
- [ ] 3. 小米 10S 实测：静音短会话 10 次全部 `VAD_SILENT`、没有文本提交；说「嗯」「好」「对」等短词仍能识别；正常长句不受影响。命令与日志路径记入 `docs/internal/research/`。
- [x] 4. `./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。（2026-12-31 三项均通过：143 项单元测试无失败，lintDebug 无错误，assembleDebug 产出 370,736,124 B 调试包。）
- [ ] 5. 一加 13 实测（用户要求暂缓）。
