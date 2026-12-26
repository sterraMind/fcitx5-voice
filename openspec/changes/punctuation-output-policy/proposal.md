# Proposal

## Why

用户反馈识别结果句末「。」过多（CT-Transformer 标点模型与模型自带标点叠加），希望在**识别输出阶段**就不产生句末句号，而不是输出后再删除。现状 `TextPostProcessor` 的 SMART/AUTO 模式会调用标点模型补标点，且默认 `punctuationMode=SMART`。

## What Changes

- 默认输出策略改为「无句末标点」：识别结果在进入 `commitText` 前去除句末句号/问号/叹号等句末标点；默认不再调用 CT-Transformer 标点模型。
- 保留设置项供需要标点的用户开启（`punctuationMode` 三档语义不变，但默认值改为 OFF，且 OFF 语义明确为「输出不含句末标点」）。
- 标点模型默认不加载，节省约 150MB 内存与加载时间；用户开启时才加载。

## Impact

- `TextPostProcessor.kt`、`AppSettings.kt`、`SettingsActivity`、`strings.xml`（四语言）。
- 行为变化：默认识别输出不再带句末标点；需要标点的用户需手动开启标点模式。