# Design

## Context

现状（`voxstroke/main` = b917f5a）：`AppSettings.kt:105-113` 的 `PunctuationMode` 含 OFF，`fromCode` 回退 KEEP；`AppSettings.kt:184` 默认 `punctuationMode=KEEP`；`AppSettings.kt:194-195` 的 `effectivePunctuationMode` 已按「开关关 → OFF；开关开 → 模式」合成；`SettingsActivity.kt:900-904` 的 `PUNCTUATION_MODES` 只含 KEEP/SMART/AUTO，下拉已无「关闭」选项；但 `SettingsActivity.kt:461` 的 `readSettings()` 在开关关闭时仍把 `punctuation_mode` 写回 `off`，旧版升级用户也可能带着 `punctuation_mode=off` 的存储值。标点模型加载条件在 `TextPostProcessor.kt:11-13`（OFF 与 KEEP 不加载）与 `VoiceInputMethodService.kt:785-786`（仅 AUTO/SMART 加载），都消费 `effectivePunctuationMode`。

## Goals / Non-Goals

**Goals:**

- 标点开关状态只有一个持久化来源：`use_punctuation`；`punctuation_mode` 不再存储 `off`。
- 默认模式改为智能标点；下拉顺序为 智能标点/自动标点/保留模型标点。
- 旧存储 `off` 一次性迁移，其余组合有效行为不变。
- 开关关闭时高级页下拉置灰（仍可见）。

**Non-Goals:**

- 不改各模式的文本处理行为与标点模型加载条件。
- 不动 `ModelMarketFragment`、模型选择区块与底栏接线。
- 不改「完整句子加句号」开关的行为。

## Decisions

### 决策 1：迁移规则抽成纯函数，落盘放在 `AppSettings.load()`

`PunctuationSettingsMigration.migrate(usePunctuation, punctuationModeCode)`：存储值为 `off` 时返回 `(false, "smart")`，否则原样返回（缺失值回退 `"smart"`）。纯函数无 Android 依赖，单元测试直接覆盖。`load()` 读到 `off` 时用 `commit()` 一次性写回两个键（与 `AppSettings.kt:338` 生成 token 的做法一致），之后的读取走正常路径，不再写回。设置导入（`SettingsTransfer.parse`）不做落盘迁移：含 `off` 的 JSON 解析后经界面显示与 `onPause` 保存自然回到不变式（开关关 + smart），有效行为等价。

### 决策 2：默认模式从 KEEP 改为 SMART

`AsrSettings.punctuationMode`、`fromStoredValues` 参数默认值、`PunctuationMode.fromCode` 回退值统一改为 SMART；`AppSettings.load()` 的 `KEY_PUNCTUATION_MODE` 默认值同步。影响面：新安装与「恢复默认」后走智能标点（会加载标点模型），这是任务要求的目标行为。`SettingsTransferTest` 对缺失字段的断言同步改为 SMART。

### 决策 3：界面读写不再产生 `off`

`showSettings` 用 `settings.usePunctuation` 直接驱动开关与置灰状态，`lastPunctuationMode` 兜底从 KEEP 改为 SMART；`readSettings` 始终存储 `lastPunctuationMode`（下拉只含三个非 off 模式），不再在开关关闭时把模式改写成 OFF。有效关闭状态继续由 `effectivePunctuationMode` 从开关推导，`TextPostProcessor` 与 `VoiceInputMethodService` 无需改动。

### 决策 4：置灰用 `isEnabled`

与 `modelSpinner.isEnabled`（`SettingsActivity.kt:483`）同一做法：开关监听器与 `showSettings` 同步 `punctuationModeSpinner.isEnabled`。Spinner 置灰后选项文字仍可见、不可点击。

## Risks / Trade-offs

- 默认模式变化会改变新安装的输出观感与内存占用（多加载约 72 MB 标点模型）：属于任务定义的目标行为，真机验证留给主会话。
- 迁移只在 `AppSettings.load()`（SharedPreferences 读取路径）执行；导入旧 JSON 不写盘，但首次保存后存储回到不变式，有效行为不受影响。

## Migration Plan

1. 先提交 OpenSpec 变更（proposal/spec/design/tasks），`openspec validate --strict` 通过。
2. 实现提交：AppSettings 迁移与默认值、SettingsActivity 界面逻辑、四语言字符串、单元测试。
3. 真机验证项在 tasks.md 留空，注明由主会话在测试机空闲后执行。
