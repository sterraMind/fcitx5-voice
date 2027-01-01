# Tasks

- [x] 1. OpenSpec 变更提案、spec 增量与设计（本目录）。验证：`openspec validate punctuation-single-source --strict` 退出码 0。（2027-01-02 完成，两次复核均退出码 0。）
- [x] 2. 迁移规则抽成 `PunctuationSettingsMigration` 纯函数并接入 `AppSettings.load()`：存储 `punctuation_mode=off` 时一次性写回 `use_punctuation=false`、`punctuation_mode=smart`；默认模式改为 `smart`。验证：单元测试覆盖迁移（存储 off → 开关关 + smart；存储 smart → 不变）。（2027-01-02 完成，`PunctuationSettingsMigrationTest` 覆盖迁移、未知码回退与默认值。）
- [x] 3. `effectivePunctuationMode` 四种组合单测：开关开 + smart/auto/keep → 对应模式；开关关 → off。（2027-01-02 完成，并入 `PunctuationSettingsMigrationTest`。）
- [x] 4. 设置页：下拉顺序改为 智能标点/自动标点/保留模型标点，开关关闭时下拉置灰（仍可见），读回写不再产生 `off`；通用页开关描述与高级页模式标签、模式说明四语言同步。验证：`:app:testDebugUnitTest` 含 `LocaleResourcesTest`。（2027-01-02 完成，150 个用例 0 失败。）
- [x] 5. `./gradlew.bat --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过并按 Conventional Commits 提交。（2027-01-02 完成，退出码 0，lint 0 错误，提交见本变更的两个提交。）
- [ ] 6. 真机验证（待测试机空闲后由主会话执行）：旧版本升级路径迁移一次性生效；通用页开关关闭后高级页下拉置灰；开关切换后识别输出带/不带标点；「完整句子加句号」行为不变。
