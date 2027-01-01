# Proposal: streaming-display

## Why

用户提出新需求：「流式上屏，可以把候选字、自动纠正后的字放在空白区域」，并明确标注这是低优先级的优化需求。

现状（以 `docs/openspec-streaming-and-language-filter` 分支基线 `b917f5a` 核实）：

- 录音期间 PCM 分块进入识别引擎，VAD 切出的段落即完成即提交上屏（`VoiceInputMethodService.kt:545` 起的录音回调）；整段录音没有停顿时，所有段落在停止后由 `finish()` 统一识别并提交（`VoiceInputMethodService.kt:837`）。无论哪条路径，用户在文字出现前都看不到任何中间结果。
- 标点、替换规则与纠正都在提交前完成，用户无法在提交前看到「识别原文（候选）」与「纠正后文字」的差别；自动纠正（可选云端 LLM 润色）更是全程不可见。
- 面板布局（`app/src/main/res/layout/input_view.xml`）：顶行只有一行状态文字（`input_view.xml:50`），中部是麦克风圆盘与波形（`input_view.xml:87-108`），其余中部与底部为空白区域，可承载预览。

也就是说，「流式上屏」缺的是两件事：识别过程中的可见反馈（已完成段落、候选与纠正后文字先展示），以及用户可预期的上屏时机。

## What Changes

- **ADDED** `voice-input`/streaming-display：语音面板空白区域新增预览显示区。录音与识别过程中，已完成段落的纠正后文字（主体）与识别原文（候选，次要样式）按段落顺序展示在预览区。
- 上屏时机改为可预期：预览中的段落先展示，录音停止且全部段落识别、纠正完成后一次性提交上屏；取消录音时丢弃全部未提交内容。
- 布局变化限于 `input_view.xml` 空白区域的预览区，面板总高度不变；顶行状态文字配合预览阶段显示。
- 字符串资源四语言同步新增预览与阶段提示文案。
- 低优先级：本变更排在提交后纠正、识别语言过滤等行为性变更之后实现。

## Impact

- Affected specs: `voice-input`（streaming-display 能力：新增）。
- Affected code: `app/src/main/res/layout/input_view.xml`（预览区）、`VoiceInputMethodService.kt`（预览渲染与提交时机）、`SherpaAsrEngine.kt`（逐段结果回调，如实现需要）、四套 `strings.xml`。
- 行为变化：长语音从「录音中段落完成即上屏」变为「先预览、结束后整体上屏」，首次文字出现时间后移，需要真机实测数据支撑取舍（见 design 与 tasks 第 1 项）。
- 关联变更：与未归档变更 `post-commit-correction`（composing 预览 → 定稿/修正）在提交时机上重叠，实现前需协调边界（见 design Open Questions）。
- 风险：预览内容与最终上屏内容可能不一致（纠正失败回退原文、段落被撤回），预览标注必须能让用户分辨哪一层文字将被上屏。

## Non-goals

- 不引入流式识别模型（sherpa-onnx 流式 zipformer transducer），首版不更换模型、不改变识别管线。
- 不改变标点、替换规则、大小写等后处理行为。
- 不做多候选切换（SenseVoice 无 N-best 输出，候选层只有识别原文一列）。
