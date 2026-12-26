# Proposal

## Why

用户目标：切换到语音输入时模型在 100ms 内完成加载。现状是每次进入语音输入或切换模型时同步初始化 `OfflineRecognizer`（SenseVoice INT8 约 238MB，冷加载数秒），期间界面显示「模型初始化中」。100ms 无法靠读盘达成，只能靠**识别器实例缓存（预热）**：已加载的模型在内存中保持，切换时只做指针切换。

## What Changes

- 引入识别器缓存池：按 `modelId` 缓存已构建的 `SherpaAsrEngine`/`OfflineRecognizer`，IME 进程存活期间保留（上限 1–2 个，LRU 淘汰，避免内存翻倍）。
- 预热时机：IME 进程启动后、设置中切换模型后、每次识别会话结束后（异步预热下一个最可能使用的模型）。
- 命中缓存时切换耗时目标 ≤100ms（实测记录）；未命中时后台加载并显示进度，不阻塞录音开始以外的操作。
- 内存不足时捕获分配失败，提示「内存不足」并回退到 CPU 单线程小批处理；本轮只实现不实测（用户暂无场景）。

## Impact

- `SherpaAsrEngine.kt`、`VoiceInputMethodService.kt`、新增 `RecognizerCache`（或并入 `ModelManager`）。
- 内存占用上升（每个缓存模型约 250–600MB），需要 LRU 上限与低内存回调释放。