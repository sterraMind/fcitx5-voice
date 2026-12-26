# Spec Delta

## ADDED Requirements

### Requirement: 已提交片段的事后修正

系统 SHALL 允许用户在语音输入结束后修正最近一次提交的文本片段；修正 SHALL 通过标准 InputConnection 接口完成，不需要宿主应用配合。

#### Scenario: 修正上一句
- **WHEN** 用户完成一次语音输入并点击修正入口
- **THEN** 最近提交的片段进入可编辑状态，编辑完成后替换原片段

#### Scenario: 片段不可修正
- **WHEN** 宿主输入框已失焦或片段范围已失效
- **THEN** 系统提示无法自动修正，且不破坏输入框现有内容