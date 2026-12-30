# Proposal

## Why

小米 10S 实测（v1.13.8 与 v2.0.4 都相同）：应用识别前进程 PSS 约 107–115 MB，第一次识别完成后升到约 500 MB（14 轮后 501–516 MB），语音面板收起、不再输入时也不释放。`VoiceInputMethodService.kt:70-74` 的 `RecognizerCache`（容量 2，LRU 驱逐时 `release()`）会一直保留已加载的识别引擎，只有 `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` 和 IME 销毁时才释放。用户切换过两个模型时，两个引擎会同时在内存里。

用户的要求：把「模型常驻 / 不常驻」做成设置项由用户自己选择，并且本地 ASR 服务端也适用同一选择。参考现有 fork `kamjin3086/andriod-voice-ime` 的 `ModelResidency` 实现（`RESIDENT` 默认、`IMMEDIATE`、`FIVE_MINUTES` 等档位，面板收起触发空闲计时，`ResidentAsrModel.markIdle/evictIfIdle` 加 generation 校验）。该 fork 的说明文档写明真机内存回落与重载耗时尚未实测，本项目需要在小米 10S 上补测。

升级 sherpa-onnx 不能解决这个问题（v2.0.4 的驻留内存与 v1.13.8 相同），所以本变更与升级解耦。

## What Changes

- 设置页新增「模型驻留」选项，档位：常驻（默认）、收起面板后立即释放、5 分钟、30 分钟。档位持久化在 `AppSettings`。
- 非「常驻」档位下，从语音面板隐藏的时刻开始空闲计时；到期且没有进行中的识别时释放当前识别引擎（recognizer、VAD、标点处理器）以及缓存里其它引擎。
- 重新打开面板或开始一次新的识别时取消待定释放。释放后的下一次识别自动重新加载模型，输出与常驻时一致；迟到的旧识别结果不得写入输入框。
- 设置变更立即生效：切到更短的档位且已超过时限时立即释放；切回「常驻」时停止计时释放。
- 本地 ASR 服务端（`phone-asr-http-server`）遵循同一驻留档位：服务运行期间，非「常驻」档位在最后一次请求完成后按同一时长计时释放，下一次请求自动重载；「常驻」档位在服务停止时才释放。
- 默认值保持「常驻」，不改变现有行为。

## Impact

- `AppSettings` 新增驻留档位字段与默认值；`RecognizerCache` / `VoiceInputMethodService` 增加空闲释放计时与重新加载路径；`SettingsActivity` 新增选项与四语言 strings（`LocaleResourcesTest`）；ASR 服务端实现时复用同一策略。
- 内存：非「常驻」档位在空闲到期后释放引擎，进程内存回落到加载模型前的水平（具体数值待真机实测）。
- 交互：非「常驻」档位下，释放后的首次识别需要重新加载模型，首字延迟变长（加载耗时待真机实测）。
- 不涉及：模型推理逻辑、模型市场、sherpa-onnx 版本。
