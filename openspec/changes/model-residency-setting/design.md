# Design

## Context

`VoiceInputMethodService.kt:70-74` 的 `engineCache = RecognizerCache<SherpaAsrEngine>(capacity = 2, loader = ..., onEvict = { it.release() })` 以模型 id 为键缓存已加载引擎，LRU 容量 2；`RecognizerCache.kt` 提供 `get/markReady/markMissing/evict/release/releaseExcept/readyModelIds`。释放入口目前只有两处：`VoiceInputMethodService.kt:250-256` 的 `onTrimMemory(level >= TRIM_MEMORY_RUNNING_LOW)` 调 `releaseExcept(keepModelId)`，以及 `VoiceInputMethodService.kt:235-247` 的 `onDestroy` 调 `release()`。没有空闲计时，面板隐藏（`onFinishInputView`，`VoiceInputMethodService.kt:222-233`）时只停止录音与 `resetAsr()`，不释放引擎。

`SherpaAsrEngine.kt:380-387` 的 `release()` 负责释放 recognizer、VAD 与标点处理器，所以释放引擎即释放全部模型内存。标点模型只在 `effectivePunctuationMode != OFF/KEEP` 时加载（`TextPostProcessor.kt:97-99`）。

内存观测（小米 10S，docs/internal/sherpa-onnx-204-mi10s-regression.md 与 sherpa-onnx-1138-baseline-mi10s.md）：识别前 PSS 约 107–115 MB，第一次识别后约 500 MB；常识与资产清单（`sensevoice/model.int8.onnx` 228 MB、`punctuation/model.int8.onnx` 72 MB）说明这 400 MB 是模型权重 + ONNX Runtime 工作区。释放引擎能否回落、回落多少，以及重新加载需要多久，都必须在真机上量。

## Goals / Non-Goals

**Goals:**
- 新增用户可选的「模型驻留」档位，默认「常驻」；非「常驻」时按空闲时长释放引擎，下一次使用自动重载。
- IME 与本地 ASR 服务端共用同一个档位。
- 并发安全：识别中不释放，迟到的旧结果不写入输入框。

**Non-Goals:**
- 不解决 ONNX Runtime / sherpa-onnx 自身的每轮内存增长（上游 issue #3979，v1.13.8 与 v2.0.4 都有）；本变更只保证空闲时把已加载的引擎放掉。
- 不做「识别前预热」或「空闲时后台预加载」。
- 不改模型列表、模型市场与推理代码。

## Decisions

### 决策 1：档位与默认值

`ModelResidency` 枚举（放进 `AppSettings.kt` 或单独文件）：

| 档位 | 持久化值 | 空闲时长 | 含义 |
| --- | --- | --- | --- |
| 常驻（默认） | `resident` | 不释放 | 现有行为 |
| 收起面板后立即释放 | `immediate` | 0 | 面板隐藏即释放 |
| 5 分钟 | `5m` | 300 000 ms | 面板隐藏后 5 分钟释放 |
| 30 分钟 | `30m` | 1 800 000 ms | 面板隐藏后 30 分钟释放 |

默认「常驻」，与 `kamjin3086/andriod-voice-ime` 的 `ModelResidency.RESIDENT` 默认一致；档位名与顺序对齐该 fork 的 `ModelResidency` 枚举（`RESIDENT`、`IMMEDIATE`、`FIVE_MINUTES` 等）。四语言 strings 各自提供档位标签。

### 决策 2：触发点与计时器

- `VoiceInputMethodService.onFinishInputView`（面板隐藏）和 `onWindowHidden()` 之后调用 `scheduleIdleRelease()`：若档位不是 `resident`，用 `mainHandler.postDelayed(releaseRunnable, idleMillis)`（`immediate` 即 0 ms；实际投递到 `asrExecutor` 执行）。每次重新计时前先 `removeCallbacks`，保证只有一个待定释放。
- `onStartInputView` 与 `toggleRecording` 开始录音时调用 `cancelIdleRelease()`。任何一次识别开始时同样取消。
- `releaseRunnable` 在 `asrExecutor` 上执行 `engineCache.release()`，然后把 `asrEngine` 置空；`recognizeWhenStopped` / 录音状态非空闲时（`recorder().state != IDLE || recordingSessionActive`）放弃本轮释放并等识别结束再计时。
- 引擎重新加载沿用现有路径：`asrExecutor` 上的 `ensureEngine` 发现缓存没有 READY 项时重新 `engineCache.get` + 加载（`VoiceInputMethodService.kt:561-615`）。

### 决策 3：并发与代次

识别结果提交前已有 `inputSession` / `recordingGeneration` 校验（`VoiceInputMethodService.kt:166/225`）；本变更在此基础上让「释放」不重置这些计数器，只在引擎释放时把 `asrEngine` 置空。迟到的回调因为 `engineCache` 里已经没有对应条目而拿不到旧引擎；若回调仍持有旧引用，提交前再比较会话代次即可丢弃。`RecognizerCache` 方法已 `@Synchronized`；`release()` 在 `asrExecutor` 单线程上与识别串行执行，不做并发释放。

### 决策 4：设置变更立即生效

`SettingsActivity` 写入档位后，`VoiceInputMethodService.reloadAsrIfSettingsChanged()`（`onStartInputView` 已调用）与 `SharedPreferences` 监听（若已存在）之外，最直接的是：每次 `scheduleIdleRelease()` / `cancelIdleRelease()` 都重新读取 `AppSettings.load(this).modelResidency`。切到更短档位且面板已隐藏时用 `mainHandler.post { ... }` 立即按新档位排程（已有上次隐藏时刻时按已过去时间折算，或直接按新档位全时长），切回「常驻」则 `removeCallbacks`。

### 决策 5：服务端复用

抽一个进程级单例 `EngineResidency`：维护 `activeOwners: MutableSet<String>`（`ime`、`server`）与一个 `mainHandler` 计时器；`acquire(owner)` 把 owner 加入并取消计时；`release(owner)` 移除 owner，若集合为空且档位不是「常驻」则按时限 `postDelayed` 触发 `engineCache.release()`（`asrExecutor` 执行）。IME 在 `onStartInputView`/开始识别时 `acquire("ime")`、`onFinishInputView`/`onWindowHidden` 时 `release("ime")`；`AsrServerService` 在启动引擎/收到请求时 `acquire("server")`、每个请求完成时 `release("server")`，服务停止时直接调用 `engineCache.release()`。`activeOwners` 非空时两个使用者都不会触发释放，从而不需要引用计数；计时逻辑用可注入的 `scheduler` 与 `nowMillis` 便于单测。

### 决策 6：与 onTrimMemory 的关系

保留 `onTrimMemory` 的 `releaseExcept(keepModelId)`；它与空闲释放不冲突（都走 `engineCache`）。

## Risks / Trade-offs

- 非「常驻」下首次识别要重新加载模型，首字延迟变大；设置页档位说明文字需要写明这一点。
- 释放后内存可能不会回落到识别前（ONNX Runtime 分配器 / malloc 碎片），需要真机实测确认；若回落不明显，在文档里如实记录并评估是否调整档位默认值。
- 识别中到达时限时释放推迟，若识别异常卡住，释放不会执行；依赖识别超时。

## Open Questions

- 引擎释放后小米 10S 的 PSS 实际回落到多少、重新加载耗时多少（任务 5 实测）。
- `5m` / `30m` 之外是否还要 1 小时档位：先用四档，实测后再看。
