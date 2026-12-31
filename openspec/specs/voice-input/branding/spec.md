# voice-input/branding Specification

## Purpose

规定应用名称、包名、启动图标与上游归属在各处保持一致：启动器、系统设置、输入法列表、隐私说明与项目文档使用同一个产品名称，上游作者与许可信息始终随项目一起分发。

## Requirements

### Requirement: 品牌与归属可追溯

新仓库 SHALL 使用经用户确认的名称、Logo 与包名，并 SHALL 保留上游与第三方许可归属（LICENSE、NOTICE、THIRD_PARTY_NOTICES、模型许可证声明）。

#### Scenario: 新仓库初始化
- **WHEN** 新仓库创建首个提交
- **THEN** 仓库包含新名称与 Logo、上游归属文件与模型许可证声明

#### Scenario: 名称变更传播
- **WHEN** 用户确认新名称后更新应用标识
- **THEN** 应用名、包名、设置页标题与发布产物命名一致更新
