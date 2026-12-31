# Design

## Context

小米 10S 自检页的实测数据（2026-12-31，调试构建，SenseVoice int8 模型，同一进程连续多轮）说明「释放模型后进程内存不下降」的原因不在引擎对象，而在系统内存分配器：

| 时刻 | 存活本地分配（Debug.getNativeHeapAllocatedSize） | 进程 PSS |
| --- | --- | --- |
| 模型加载前 | 16.7–22.2 MB | 66–78 MB（第 3 轮 476 MB，沿用上一轮未归还的页面） |
| 模型加载后 | ≈452.5 MB | ≈603–614 MB |
| 引擎 `release()` 之后 | 21.8–22.2 MB | 466–519 MB |
| 再等 3 秒 | 21.8–22.2 MB | 466–519 MB |

`release()` 每轮都把存活分配从 452 MB 降回 22 MB，但 PSS 仍保留 340–390 MB：这些页面在堆里已经空闲，Android 的内存分配器（Android 11 起 bionic 使用 scudo）只在自己认定合适的时候才把空闲页面归还内核。应用现有代码没有任何主动归还的手段：`RecognizerCache.release()`、`releaseExcept()` 与淘汰回调只调用 `engine.release()`。

之前验证过的两条替代路线都不解决这个问题（`docs/internal/research/per-round-memory-growth-rootcause.md` 与 2026-12-31 的 memexp10 实验，10 轮/组，`dumpsys` 采样）：

| 会话配置 | 10 轮内 Native Heap PSS 范围 |
| --- | --- |
| 默认 | 370–853 MB（升到约 850 MB 后不再下降） |
| `EnableCpuMemArena=0` | 325–439 MB |
| `EnableMemPattern=0` | 395–446 MB |
| 两者都关 | 342–435 MB |

关闭 arena 或 mem pattern 能压低逐轮增长的幅度，但引擎释放后仍留下 320–420 MB 的空闲页面。

## Goals / Non-Goals

**Goals:**
- 引擎释放后，由应用主动把空闲本地内存归还内核，使「收起面板后立即释放」档位和 `onTrimMemory` 路径释放后的 Native Heap PSS 回到 100 MB 以内。
- 归还在后台线程执行，失败时静默降级，不影响识别与输入法主线程。
- 释放路径的调试日志带上归还前后的内存数值，便于在真机上核对。

**Non-Goals:**
- 不改变常驻档的默认行为（模型常驻时不释放，也不归还）。
- 不修改 ONNX Runtime 会话配置，不改动模型加载与识别逻辑。
- 不处理 Java 堆与图形缓冲（EGL mtrack 约 40 MB 属于输入法窗口渲染，另案处理）。
- 不在本变更里合并 `phone-asr-http-server` 分支；该分支的服务停止路径在合并时补一行调用（tasks 第 9 项）。

## Decisions

### 决策 1：用 JNI 调用 bionic `mallopt(M_PURGE)`，不引入第三方库

bionic `malloc.h`（NDK 28.1.13356709 `sysroot/usr/include/malloc.h:204-229`）提供：

- `M_PURGE`（值 -101）：Android 9（API 28）起可用，「immediately purge any memory not in use」，把空闲页面归还内核。
- `M_PURGE_ALL`（值 -104）：Android 14（API 34）起可用，扫描更彻底，耗时最多是 `M_PURGE` 的两倍。
- `M_DECAY_TIME`：只调整分配器自动回收的等待时间，回收时机仍不可控，不采用。

项目 minSdk 28，正好覆盖 `M_PURGE`。实现是一个约 20 行的 C++ 文件，编成 `libvoxstrokeheap.so`（arm64-v8a，约 4 KB），不依赖任何第三方库。不采用 `malloc_trim`（bionic 不提供）或 Java 侧 `System.gc()`（只作用于 Java 堆）。

实测（小米 10S，Android 13，4 轮 + 4 轮复跑）：`release()` 后 PSS 446–464 MB，调用 `M_PURGE` 后 118–128 MB；`dumpsys` 的 Native Heap 从 389–411 MB 降到 15–18 MB，多轮之间不再累积。单次耗时 111–136 ms。Android 13 上 `M_PURGE_ALL` 返回失败，代码按「先 `M_PURGE_ALL`，失败再用 `M_PURGE`」的顺序尝试，Android 14 及以上会走 `M_PURGE_ALL`。

### 决策 2：归还只在引擎释放路径上执行，全部在 `asrExecutor` 线程

调用点（`app/src/main/java/io/github/sterramind/voxstroke/VoiceInputMethodService.kt`）：

1. `releaseLoadedEngines()`（:295-302，驻留档位到期释放）：`engineCache.release()` 之后调用。
2. `onTrimMemory()`（:328-340，系统内存紧张）：`engineCache.releaseExcept(keepModelId)` 归还数量大于 0 时调用。
3. `RecognizerCache` 的淘汰回调 `onEvict`（:73，加载新模型时淘汰旧模型）：`it.release()` 之后调用。

三处都已经运行在 `asrExecutor`（:32，单线程执行器）上，满足「主线程不执行」的约束。LRU 淘汰发生在新引擎创建完成之后（`RecognizerCache.put` 与容量裁剪），新引擎正在使用的页面不会被归还。

不在 `onDestroy()`（:309-326）调用：进程即将结束，执行器也即将关闭。

### 决策 3：归还方式封装在 `NativeHeapRelease`，可注入、不抛异常

新增 `NativeHeapRelease.kt`（main 源集）：懒加载 `voxstrokeheap`，`release()` 返回归还方式（2 = `M_PURGE_ALL`，1 = `M_PURGE`，0 = 未执行）。`System.loadLibrary` 抛 `UnsatisfiedLinkError` 或 `mallopt` 异常时记录原因并返回 0。JNI 调用通过构造时传入的函数对象进入，JVM 单元测试用假实现覆盖三种返回值与异常路径。

### 决策 4：归还耗时记入释放日志

`RESIDENCY_RELEASE`、`TRIM_RELEASE` 与淘汰日志增加字段：`nativeAllocKiB`（释放后）、`pssKiB`（释放后）、`purgeMode`、`purgeMs`、`pssAfterPurgeKiB`。小米 10S 上下一次加载不受归还影响的证据：同一进程、同一构建，关闭归还得 10.9/9.8/10.5 秒，开启归还得 10.1/10.0/9.9 秒（当时设备被另一个 4 线程进程占用 CPU，绝对值偏大，两组条件相同可直接比较）。无干扰时模型加载约 1.6 秒。

### 决策 5：构建与 CI

`app/build.gradle.kts` 增加 `ndkVersion = "28.1.13356709"` 与 `externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }`。CI 的 `android.yml` 与 `release.yml` 在 Gradle 步骤之前执行 `sdkmanager "ndk;28.1.13356709" "cmake;3.22.1"`。只编译 arm64-v8a（现有 `abiFilters` 已限定）。

调试构建在复用旧打包文件时出现过 22 MB 的空洞：`libonnxruntime.so` 被重新裁剪后，增量打包把旧条目删掉并在文件末尾追加新条目，旧位置留下约 21.8 MB 的空白（`.tmp-run/orch/apkalign.py` 解析结果）。这是增量打包的产物，不是库本身的体积；任务 6 用干净构建目录与发布构建核对实际差值。

## Risks / Trade-offs

- `M_PURGE` 在归还页面上有 111–136 ms 的开销，放在后台线程，不影响输入。
- `M_PURGE` 只归还空闲页面，不改变存活对象，识别结果不变；任务 3 的单元测试与任务 4 的真机对比负责核对。
- 归还后的页面如果被下一个模型重新使用，需要重新缺页，但实验显示下一次加载耗时没有增加。
- 引入 NDK 构建后 CI 需要安装 NDK 与 CMake，首次构建时间变长。

## Migration Plan

- 纯新增，无数据迁移；默认行为（常驻档）不变。
- 回滚方式：还原 `app/build.gradle.kts` 的 NDK 配置与三个调用点，删除 `app/src/main/cpp/`。

## Open Questions

- 发布构建（R8、`bundleModelsInRelease=true`）的 APK 体积差值需要实测确认（任务 6）。
- Android 14 及以上设备上 `M_PURGE_ALL` 的耗时与效果尚未实测，一加 13 按用户指示暂缓（任务 8）。
