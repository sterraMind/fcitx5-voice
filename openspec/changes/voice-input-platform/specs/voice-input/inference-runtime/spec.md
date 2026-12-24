# Spec Delta

## Purpose

定义 Rust 推理核心与 Android 外壳之间的职责边界，以及 CPU 必选路径、GPU 或 NPU 探测、失败回退、取消和资源释放等运行行为。

## ADDED Requirements

### Requirement: Rust 核心与 Android 外壳边界

系统 SHALL 由 Rust 核心提供音频前处理、语音活动检测、推理编排、解码与运行时抽象，由 Kotlin 提供 Android 输入法服务、界面、权限与生命周期；跨语言调用 MUST NOT 阻塞 Android 主线程。

#### Scenario: 主线程保持响应
- **WHEN** 输入法正在执行录音或模型推理
- **THEN** Android 主线程仍能处理点击、输入框切换与界面刷新

#### Scenario: 跨语言调用可取消
- **WHEN** 用户在推理过程中取消录音或销毁输入法服务
- **THEN** Kotlin 通过跨语言接口请求取消，Rust 核心停止任务并释放本次会话资源

### Requirement: CPU 必选路径

系统 SHALL 提供不依赖加速硬件的 CPU 推理路径，并且在没有可用 GPU 或 NPU 的设备上 MUST 能完成模型加载与语音识别。

#### Scenario: 无加速硬件设备
- **WHEN** 设备没有可用的 GPU 或 NPU 推理后端
- **THEN** 系统使用 CPU 后端完成识别并正常提交结果

### Requirement: 加速后端探测与回退

系统 SHALL 在加载模型时探测可用推理后端，按用户配置或自动策略选择 CPU、GPU 或 NPU；当所选后端初始化或推理失败时 MUST 自动回退到 CPU 并记录失败原因，且 MUST NOT 让用户看到崩溃。

#### Scenario: 加速后端初始化失败
- **WHEN** 用户选择 GPU 或 NPU 后端但后端初始化失败
- **THEN** 系统回退到 CPU 完成本次识别，并在诊断信息中记录失败原因与最终后端

#### Scenario: 用户选择自动策略
- **WHEN** 用户选择自动后端策略且设备存在可用加速后端
- **THEN** 系统选择探测到的可用后端，并在界面或诊断信息中显示当前后端

### Requirement: 模型格式校验

系统 SHALL 在加载模型前校验模型清单、必需文件、格式版本与哈希；模型格式不受支持或文件不完整时 MUST 拒绝加载并返回可读错误。

#### Scenario: 不支持的模型格式
- **WHEN** 模型清单声明的格式版本不被当前核心支持
- **THEN** 系统拒绝加载该模型并提示模型与运行时版本不兼容

### Requirement: 资源释放

系统 SHALL 在输入法服务销毁、模型切换、识别取消与识别完成后释放会话与原生资源；重复初始化与切换模型 MUST NOT 泄漏原生资源或使用已释放对象。

#### Scenario: 切换模型
- **WHEN** 用户在设置中切换到另一个已安装模型
- **THEN** 系统在新模型就绪后释放旧模型资源，后续识别使用新模型

#### Scenario: 输入法服务销毁
- **WHEN** Android 销毁语音输入法服务
- **THEN** 系统停止音频线程、取消推理任务并释放模型与原生资源
