# Design

## 命名与品牌

- 已定（2026-12-29 用户确认，第二轮）：**Voxstroke**，应用显示名、仓库名、包名统一用这个词。第一轮中文名「声迹」经核查放弃：App Store 中国区 5 个精确同名应用，GitHub 同领域项目 `maddylaneeee/ShengJi`（macOS 本地语音转写）。40 多个英文候选里，Voxtype、Saytype、Voxkey、Voxscribe、Echotype、Voxtap、Uttertype、Talkwrite、Spokewrite、InkVox、Voxpen、VoxFlow、SayKey、TalkKey、VoxPress 均已有同名应用或同领域仓库；Voxstroke 在 App Store 美区/中国区与 GitHub 零同名。核查明细见内部文档 `docs/internal/research/product-naming-2026-12-29.md`（不入库）。
- 包名与 applicationId 已定：`io.github.sterramind.voxstroke`，写法来自 GitHub 页面域名 `sterramind.github.io` 倒写，归 sterraMind 账号所有；按 Android 官方建议 applicationId 与 namespace 保持一致。未采用 `app.`、`im.`、`com.` 前缀，因为这些是真实域名后缀，需要先拥有对应域名。Fcitx5 / SenseVoice 等商标词不进入产品名与包名。
- Logo 已选定：`mic-lines.svg`（麦克风轮廓，下方声波渐变为三行文字线，512×512 圆角底、扁平几何、单色可反白，存于内部设计稿不入库）。未选的两个候选：`wave-bubble.svg`（对话气泡内三条声波柱）、`wave-to-text.svg`（声波、箭头、三行文字）。

## 仓库与迁移

- 新仓库（public）已建，2026-12-29 全量推送旧仓库所有分支与标签；创建时名为 `sterraMind/shengji-voice`，定名 Voxstroke 后重命名为 `sterraMind/voxstroke`，GitHub 保留旧地址跳转。main 与 `fix/model-download-reliability` 同指 a1998d4（随后 docs 提交 58db941）。
- 旧仓库 `sterraMind/fcitx5-voice` 并行保留：继续接 bug 修复与稳定需求，新功能进新仓库；不 fork、不归档。
- 迁移方式：代码整体随历史迁移（版权分层见下），不做推倒重写；模块边界在新仓库内逐步重构。

## Rust 核心边界（可选，后置）

- `crates/sherpa-ffi`：封装 `libsherpa-onnx-c-api.so`（AAR 已带），暴露 `create_recognizer / accept_waveform / finish / release` 与 VAD、重采样。
- Kotlin 侧通过 JNI 调用；接口与现 `SherpaAsrEngine` 一一对应，便于渐进迁移（先替换推理编排，后替换音频前处理）。
- 构建：Gradle externalNativeBuild 或预编译 AAR；CI 增加 cargo fmt/clippy/test。
- 参考实现 `sherpa-rs`（thewh1teagle）仅作 API 设计参考，不引入为依赖（维护度低）。

## 许可与归属

- 整体维持 Apache-2.0。版权分层：上游衍生文件（15 个 Kotlin 文件、12 个上游提交）版权归上游作者 Lingxiao Li，文件头声明保留；用户新写代码版权归用户，Apache-2.0 §4 允许给自己的修改加版权声明与不同条款。
- 保留上游与 Fcitx5 生态归属声明（LICENSE / NOTICE / THIRD_PARTY_NOTICES.md）；模型权重许可证（SenseVoice=FunASR Model License、Whisper=MIT、FunASR Nano=Apache-2.0、Silero=MIT、ONNX Runtime=MIT）随包声明。
- 商标红线：产品名、仓库名、包名、图标不得含 Fcitx5 / SenseVoice / Google / Android 等商标词；与官方无关联声明保留。