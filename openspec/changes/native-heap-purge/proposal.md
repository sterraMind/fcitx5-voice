# Proposal

## Why

小米 10S（Android 13）实测，自检页在同一进程里连续做 4 轮「加载模型 → 识别 → 释放引擎」（SenseVoice int8 + CT-Transformer 标点，provider=cpu）。每轮 `engine.release()` 之后，进程存活的本地分配量（`Debug.getNativeHeapAllocatedSize()`）立刻从约 452 MB 回到约 22 MB，四轮一致；同一时刻 `dumpsys meminfo` 的 Native Heap PSS 却停在 362–411 MB，总 PSS 466–518 MB。这些页面要等系统分配器自己决定归还时才回落，时刻不可预测：第 1 轮之后约 10 秒回落到 79 MB，第 2 轮之后 15 秒内没有回落。

结论：「每轮识别后内存不降」不是应用或 sherpa-onnx 的泄漏，引擎确实被完整释放；多出来的 PSS 是系统本地分配器（Android 11 及以上的 scudo）保留的已释放页面。只看 `dumpsys meminfo` 的 PSS 会把它误判成泄漏，上游 issue #3979 报告的现象与此一致。

在释放之后调用一次 `mallopt(M_PURGE, 0)`（bionic `malloc.h`，API 28 起可用）的对照实验，4 轮结果：总 PSS 从 446–464 MB 降到 121–128 MB，Native Heap PSS 14–18 MB，四轮之间没有增长；调用耗时 111–136 ms。

## What Changes

- 新增一个极小的 JNI 库 `libvoxstrokeheap.so`（CMake + NDK 构建，4,280 字节），只提供一个函数：请求系统本地分配器立即归还空闲页面。先试 `M_PURGE_ALL`（API 34 起），被拒绝时用 `M_PURGE`（API 28 起）；两者都被拒绝时不做任何事，也不报错。
- 应用在每次释放识别引擎之后，在后台线程执行一次归还请求。释放入口包括：驻留档位到期释放、`onTrimMemory` 驱逐、识别缓存的 LRU 驱逐、本地 ASR 服务端释放引擎。主线程不执行这个请求。
- 释放日志补充归还前后的存活本地分配量与 PSS，用来区分「已释放但页面未归还」和「未释放」。
- 构建新增 NDK（28.1.13356709）与 CMake（3.22.1）；CI 流水线显式安装这两个组件。

## Impact

- 代码：`app/build.gradle.kts`（`ndkVersion`、`externalNativeBuild`）、`app/src/main/cpp/CMakeLists.txt`、`app/src/main/cpp/heappurge.cpp`、新增 `NativeHeapRelease.kt`、`VoiceInputMethodService.kt` 与 `RecognizerCache.kt` 的释放入口、本地 ASR 服务端的释放入口、`.github/workflows/android.yml` 与 `.github/workflows/release.yml`。
- 性能：每次释放引擎之后多一次 110–140 ms 的后台线程开销；释放后下一次加载模型的耗时变化需要实测（见 design.md 决策 4）。
- 体积：`libvoxstrokeheap.so` 4,280 字节；发布 APK 的体积变化需要实测（任务 6）。
- 不涉及：模型推理逻辑、驻留档位的定义、sherpa-onnx 版本。
