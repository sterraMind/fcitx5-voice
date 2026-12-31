# Tasks

- [x] 1. `input_view.xml` 增加设置按钮（建议左下角或右上角空位，避开 delete/enter/back/mic）。验证：布局预览与真机截图。
- [x] 2. `VoiceInputMethodService.inflateInputView` 绑定点击 → `startActivity(SettingsActivity)`。验证：手动点击打开设置页。
- [x] 3. 四语言 `strings.xml` 增加 `settings` 文案（实际键名 `voice_settings`）。验证：`LocaleResourcesTest` 通过。
- [x] 4. 测试机 A 验证：语音面板显示设置按钮且点击可进入设置页；截图入 `docs/internal/`。（2026-12-31 小米 10S 通过，证据在 `docs/internal/verification/mi10s-2026-12-31/`）
- [ ] 5. 测试机 B 仅安装验证。
- [x] 6. `gradlew --no-daemon test lintDebug assembleDebug` 通过。（2026-12-31 在 main `9c92dc9` 上通过：106 个单元测试全部通过，lint 0 个错误，日志 `R:\Temp\opencode\voxstroke-main-integrated-1.log`）