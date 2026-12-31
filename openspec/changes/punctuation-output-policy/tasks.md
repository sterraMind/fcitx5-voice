# Tasks

- [x] 1. `AppSettings`：`punctuationMode` 默认值改为 `OFF`；`effectivePunctuationMode` 语义不变。验证：单测默认值断言。
- [x] 2. `TextPostProcessor`：OFF 模式输出去除句末标点（句号/问号/叹号及其中英文形式），并压缩多余空白；确认不会先加标点再删除。验证：`TextPostProcessorModeTest` 增加「默认配置输出无句末标点」用例。
- [x] 3. 标点模型仅在 `effectivePunctuationMode != OFF` 时加载（`VoiceInputMethodService.initializeAsr`）。验证：代码审查 + 手动确认默认启动不加载标点模型。
- [x] 4. 测试机 A 验证：默认设置下识别输出无句末句号；截图与日志入 `docs/internal/`。（2026-12-31 小米 10S 通过，证据在 `docs/internal/verification/mi10s-2026-12-31/`）
- [ ] 5. 测试机 B 仅安装验证。
- [x] 6. `gradlew --no-daemon test lintDebug assembleDebug` 通过。（2026-12-31 在 main `9c92dc9` 上通过：106 个单元测试全部通过，lint 0 个错误，日志 `R:\Temp\opencode\voxstroke-main-integrated-1.log`）