# Proposal: recognition-language-filter

## Why

用户希望自己控制模型识别哪些语言：「用户能不能自己限制这个模型识别哪些语言啊，比如我根本就不需要识别粤语」，并补充说明要的是「可以只限制某种语言然后也可以限制不识别某种语言」，且明确保持混合识别：「那我肯定还是要混合识别的呀」。

现状（在 `docs/openspec-streaming-and-language-filter` 分支的 `b917f5a` 提交上核实）：

- 设置项「识别语言」是单选下拉（自动 / 中文 / 粤语 / 英语 / 日语 / 韩语），定义在 `RecognitionLanguage`（`app/src/main/java/io/github/sterramind/voxstroke/AppSettings.kt:82-91`），界面在 `SettingsActivity.kt`（`recognition_language` 下拉，`SettingsActivity.kt:238`、`318`、`420`、`449`）。
- 单选一种语言时把该语言代码传给 SenseVoice 的 `language` 参数；自动时传空字符串，由模型默认自动检测（`SherpaAsrEngine.kt:183-193`）。
- SenseVoice 只有一个 `language` 参数（取值 `auto/zh/en/ko/ja/yue`），没有多语言白名单参数；「识别这几种、不识别那种」在参数层无法表达。
- sherpa-onnx 的 `OfflineRecognizerResult.getLang()`（v1.13.8 与 v2.0.4 均存在，已用 javap 核实）返回模型检测到的语种，可用于识别后的语种过滤；官方文档示例输出形如 `"lang": "<|yue|>"`，Kotlin 侧返回的确切字符串格式尚未在设备上核实。

问题：用户要么全自动（不需要的粤语照样上屏），要么强制单语（中英混合识别被破坏）；两个诉求无法同时满足。

## What Changes

- **MODIFIED** 设置项「识别语言」从单选下拉改为三种模式：
  - 自动：现状，保持中英等混合识别不变，不加过滤；
  - 只识别某些语言：中文、粤语、英语、日语、韩语多选；
  - 不识别某些语言：同一组语言多选。
- 语义（详见 design）：「只识别」且只选一种语言时，把该语言传给 SenseVoice 的 `language` 参数强制单语；「只识别」选了多种、或「不识别」模式时，仍按自动识别，识别完成后读取结果语种（`getLang()`），语种落在排除范围内的这次识别不上屏，并在面板状态行显示提示（例如「检测到粤语，已忽略」）。
- 旧设置值一次性迁移：auto→自动；zh→只识别[中文]；en→只识别[英语]；yue→只识别[粤语]；ja→只识别[日语]；ko→只识别[韩语]。
- 界面形态：模式单选加语言多选列表（推荐方案与取舍见 design）。
- **ADDED** `voice-input`/recognition-language-filter 能力 spec：模式切换、多选、单语强制、语种被忽略时的提示与不上屏、旧值迁移、自动模式混合识别不变。

## Impact

- Affected specs: `voice-input`（recognition-language-filter 能力：新增）。
- Affected code: `app/src/main/java/io/github/sterramind/voxstroke/AppSettings.kt`（设置模型与旧值迁移）、`SettingsActivity.kt`（模式与多选界面）、`SherpaAsrEngine.kt`（language 参数语义扩展与语种过滤）、`VoiceInputMethodService.kt`（被忽略语种的状态提示）、四套 `strings.xml`。
- 风险：强制 `zh` 可能影响中英混说时英文单词的识别（SenseVoice 单语模式的已知代价，见 design 风险）；`getLang()` Kotlin 侧返回格式尚未在设备上核实，解析格式错误会导致过滤失效（tasks 第 1 项先实测）。
- 依赖：实现前需在小米 10S 上记录 `getLang()` 的实际返回（中文、粤语、英语、中英混合各一例）。

## Non-goals

- 不改变 SenseVoice 模型本身的多语言能力，不引入按语言切换的多模型方案。
- 不做一句话中途换语言的实时处理（句中语种切换依赖模型检测，超出本变更范围）。
- 自动模式下不添加任何语种过滤，保持混合识别现状。
- 不重做标点、替换规则等后处理行为。
