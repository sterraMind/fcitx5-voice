# Design

## 命名与品牌

- 候选与撞车初查见内部规划记录（不入库）§6；最终名由用户拍板。包名建议 `im.shengji.voice` 或 `io.github.<owner>.shengji` 形式，待定。
- Logo 三候选（512×512 圆角底、扁平几何、单色可反白）：
  1. `wave-bubble.svg`：对话气泡内三条声波柱，末笔化作一个点（「声音留下痕迹」）。
  2. `mic-lines.svg`：麦克风轮廓，下方声波渐变为三行文字线（声音变文字）。
  3. `wave-to-text.svg`：左侧声波、中间变换箭头、右侧三行文字（最直白）。

## Rust 核心边界

- `crates/sherpa-ffi`：封装 `libsherpa-onnx-c-api.so`（AAR 已带），暴露 `create_recognizer / accept_waveform / finish / release` 与 VAD、重采样。
- Kotlin 侧通过 JNI 调用；接口与现 `SherpaAsrEngine` 一一对应，便于渐进迁移（先替换推理编排，后替换音频前处理）。
- 构建：Gradle externalNativeBuild 或预编译 AAR；CI 增加 cargo fmt/clippy/test。
- 参考实现 `sherpa-rs`（thewh1teagle）仅作 API 设计参考，不引入为依赖（维护度低）。

## 许可与归属

- 保留上游与 Fcitx5 生态归属声明；模型权重许可证（SenseVoice=FunASR Model License、Whisper=MIT、FunASR Nano=Apache-2.0）随包声明。
- 新代码许可由用户选择；在 LICENSE 定稿前新仓库标记为 private。