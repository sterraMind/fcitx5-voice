# Spec Delta

## ADDED Requirements

### Requirement: sherpa-onnx 运行版本

应用 SHALL 使用经过回归验证的 sherpa-onnx 版本；升级 SHALL 保持既有识别、标点与 VAD 行为。

#### Scenario: 升级后回归
- **WHEN** 依赖升级到 `v2.0.4`
- **THEN** 构建、lint 与单元测试通过；真机上现有模型识别结果、标点输出与 VAD 尾部行为与升级前一致；重复推理内存无持续增长；CPU 回退与 QNN 回退路径有效
