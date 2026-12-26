# Spec Delta

## ADDED Requirements

### Requirement: 记忆词库自动修正

系统 SHALL 允许用户维护「误识别写法 => 正确写法」词库，并在识别结果提交前按词库自动替换；替换 SHALL 在标点与大小写处理之前执行，且 SHALL NOT 依赖联网。

#### Scenario: 词库命中
- **WHEN** 识别输出包含词库中的误识别写法
- **THEN** 提交到输入框的文本中该写法被替换为正确写法

#### Scenario: 空词库
- **WHEN** 词库为空
- **THEN** 识别输出不受影响