# Spec Delta

## ADDED Requirements

### Requirement: 内置模型在市场统一展示

安装包内置的模型 SHALL 出现在模型市场中并标注为已内置；用户可对内置模型执行切换与重装，但 SHALL NOT 通过市场删除内置模型本体。

#### Scenario: 查看内置模型
- **WHEN** 用户打开模型市场
- **THEN** 内置模型以「已内置」状态列出，显示大小、许可证与来源

#### Scenario: 重装内置模型
- **WHEN** 用户对内置模型点击重装
- **THEN** 系统重新下载并校验该模型，完成后替换现有副本

## ADDED Requirements

### Requirement: 双形态发布包

每次版本发布 SHALL 同时产出内置模型与不内置模型两个 arm64-v8a 安装包；不内置模型的安装包 SHALL 在首次使用时引导用户到模型市场下载模型。

#### Scenario: 不内置模型版本首次使用
- **WHEN** 用户安装不内置模型的版本并首次使用语音输入
- **THEN** 应用提示缺少模型并跳转到模型市场，而不是崩溃或静默失败