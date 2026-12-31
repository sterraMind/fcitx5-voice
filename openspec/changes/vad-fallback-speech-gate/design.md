# Design

## Context

- `SherpaAsrEngine.finish()`（`app/src/main/java/io/github/sterramind/voxstroke/SherpaAsrEngine.kt:295-320`）在 `shouldDecodeFullRecording(vadSegmentCount, samples.size)` 为真时对整段录音做识别。
- `SileroVadSegmenter.stats()`（`SileroVadSegmenter.kt:18-22`、`:65`）已经给出 `frameCount / speechFrameCount / maxProbability`，其中 `speechFrameCount` 统计语音概率大于等于 `threshold` 的帧数（`SileroVadSegmenter.kt:78`），`threshold` 来自用户设置的语音门槛 `vadThreshold`（默认 0.25，`AppSettings.kt:183`），帧长 512 个采样点，也就是 32 毫秒。
- 本地 ASR 服务端的转写（`AsrServerService.transcribe()`）与流式会话都经由引擎的 `acceptAudio()` 与 `finish()`，所以改引擎即同时覆盖三条路径（输入法、转写接口、流式接口）。

## Goals / Non-Goals

**Goals:**

- 纯静音的录音不调用识别模型，不向输入框写文本。
- VAD 没有切出段的短词仍然整段识别，不漏字。
- 判定依据写进调试日志，真机上可以核对。

**Non-Goals:**

- 不改 VAD 门槛、最短语音时长等分段参数。
- 不新增设置项。
- 不改模型与后处理。

## Decisions

### 决策 1：判定依据用「语音帧数」，沿用用户已经设置的语音门槛

`speechFrameCount` 与分段逻辑使用同一个门槛（`vadThreshold`），不引入第二个需要向用户解释的数值。实测静音的最高语音概率是 0.076，默认门槛 0.25 是它的三倍。

### 决策 2：至少 2 帧（64 毫秒）才算有语音

单帧（32 毫秒）超过门槛多由碰撞声、键盘声引起；人发出的最短音节在 100 毫秒以上，对应 3 帧以上。常量 `FALLBACK_MIN_SPEECH_FRAMES = 2`。

### 决策 3：不识别时走现有的空结果路径

`finish()` 返回空列表。输入法沿用 `status_empty_result`（「没有听清」）与 `status_empty_result_hint`（「未检测到语音，请再说一次」，`VoiceInputMethodService.kt:842`）；服务端沿用空文本的返回格式。

## Risks / Trade-offs

- 语音概率始终低于门槛的极轻说话，会从「整段识别」变成「空结果」。用户可以在设置里调低语音门槛。
- 阈值附近的噪声（例如风声敲击麦克风）如果连续超过门槛 2 帧，仍会整段识别，与变更前相同。
- 一加 13 未实测（用户要求暂缓）。
