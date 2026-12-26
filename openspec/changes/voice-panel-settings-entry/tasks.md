# Tasks

- [ ] 1. `input_view.xml` 增加设置按钮（建议左下角或右上角空位，避开 delete/enter/back/mic）。验证：布局预览与真机截图。
- [ ] 2. `VoiceInputMethodService.inflateInputView` 绑定点击 → `startActivity(SettingsActivity)`。验证：手动点击打开设置页。
- [ ] 3. 四语言 `strings.xml` 增加 `settings` 文案。验证：`LocaleResourcesTest` 通过。
- [ ] 4. 测试机 A 验证：语音面板显示设置按钮且点击可进入设置页；截图入 `docs/internal/`。
- [ ] 5. 测试机 B 仅安装验证。
- [ ] 6. `gradlew --no-daemon test lintDebug assembleDebug` 通过。