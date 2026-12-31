# Design

## 缓存结构

- `RecognizerCache`：`ConcurrentHashMap<String, CachedRecognizer>`；`CachedRecognizer` 持有 `OfflineRecognizer` + `SherpaAsrEngine` 引用与 `lastUsedAt`。
- 容量上限 2（SenseVoice 238MB + FunASR Nano 约 1GB 不可同时缓存时只保留 1 个），按 `lastUsedAt` 淘汰；`onTrimMemory(TRIM_MEMORY_MODERATE 以上)` 与 `onDestroy` 时清空。

## 时序

1. IME `onCreate` / 设置变更 / 会话结束 → `cache.warm(modelId)`（后台线程构建识别器，完成后置 ready）。
2. 用户切到语音输入 → `cache.acquire(modelId)`：ready 则立即返回（目标 ≤100ms：仅做 map 查找 + 引用计数 + 配置同步）；loading 则等待并显示进度；missing 则同步构建（回退到现状体验）。
3. 识别会话结束 → 释放引用计数，不销毁实例。

## 100ms 度量

- 在 `acquire` 命中分支记录 `System.nanoTime()` 差值，写入调试记录（`DebugRecorder` 增加 `modelSwitchMs` 字段，`meta.json` 中同为 `modelSwitchMs`；命中发生在面板打开阶段，所以数值在下一次录制开始时写入 `meta.json`）。
- 验收：测试机 B 与测试机 A 各 10 次切换，P95 ≤ 100ms。

## 内存不足

- 构建识别器时捕获 `OutOfMemoryError` 与 sherpa-onnx 分配失败异常 → 回调 `onMemoryExhausted()` → Toast「内存不足，请关闭部分应用后重试」+ 释放缓存。