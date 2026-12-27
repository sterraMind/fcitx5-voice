# Tasks

- [x] 1. 实现提交片段跟踪（start/end 偏移、会话重置）。验证：单测 + 手动日志。
- [x] 2. 语音面板「修正」入口与 composing 替换流程。验证：测试机 A 手动操作（QQ/便签输入框）。
- [x] 3. 边界用例：失焦、用户插字、连续多次修正、取消。验证：手动 + 日志。
- [x] 4. 四语言 strings 与布局。验证：`LocaleResourcesTest`。
- [ ] 5. 测试机 A 验证通过后 测试机 B 仅安装验证。
- [x] 6. `gradlew --no-daemon test lintDebug assembleDebug` 通过。
