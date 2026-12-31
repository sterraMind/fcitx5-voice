# Tasks

- [x] 1. 新增 `app/src/main/cpp/CMakeLists.txt` 与 `app/src/main/cpp/heappurge.cpp`（JNI 函数 `Java_io_github_sterramind_voxstroke_NativeHeapRelease_nativePurge`：先 `mallopt(M_PURGE_ALL, 0)` 成功返回 2，再 `mallopt(M_PURGE, 0)` 成功返回 1，否则返回 0）；`app/build.gradle.kts` 增加 `ndkVersion = "28.1.13356709"` 与 `externalNativeBuild.cmake`（3.22.1）。验证：`:app:assembleDebug` 通过，`lib/arm64-v8a/libvoxstrokeheap.so` 小于 16 KB。
- [x] 2. 新增 `NativeHeapRelease.kt`：懒加载 `voxstrokeheap`，`release()` 返回归还方式（2 完整 / 1 普通 / 0 未执行）；`UnsatisfiedLinkError` 或其它异常时返回 0 并记录原因；JNI 调用通过可注入的函数对象进入，JVM 单元测试不加载 so。验证：`:app:testDebugUnitTest` 覆盖三种返回值与异常路径。
- [ ] 3. 接线 `VoiceInputMethodService`：`releaseLoadedEngines()` 与 `onTrimMemory` 的 `releaseExcept` 归还数量大于 0 时，在同一个 `asrExecutor` 任务里调用归还；`RESIDENCY_RELEASE` 与 `TRIM_RELEASE` 日志补充 `nativeAllocKiB`、`pssKiB`（释放后、归还后）与 `purgeMode`。LRU 驱逐与 `onDestroy` 不调用。验证：单测 + 小米 10S 调试日志。
- [ ] 4. 小米 10S 实测并记录到 `docs/internal/research/native-heap-purge-mi10s.md`：常驻档与「收起面板后立即释放」档各测一次，记录面板打开未加载、模型加载后、识别完成、收起面板释放后（含归还）四个时刻的 PSS 与 Native Heap；归还后再次识别的加载耗时与不归还时对比。自检页 A/B 数据已在该文档，输入法路径数据补齐后勾选。
- [ ] 5. CI：`.github/workflows/android.yml` 与 `.github/workflows/release.yml` 在 Gradle 步骤之前增加 `sdkmanager "ndk;28.1.13356709" "cmake;3.22.1"`；推送后确认 Android CI 通过。
- [x] 6. 发布 APK 体积：对比合并前后 `assembleRelease -PbundleModelsInRelease=true` 的 APK 文件大小，差值不超过 100 KB。已知事实（2026-12-31）：增量调试构建 385,517,671 字节里的约 21.8 MB 空白是增量打包删除旧 `libonnxruntime.so` 条目留下的产物；同一份代码在干净构建目录下的调试 APK 是 362,967,723 字节（非条目字节 232 KB），与不含本变更的构建相差不到 0.5 MB。验证：记录两个发布 APK 的大小。
- [x] 7. `./gradlew --no-daemon test lintDebug assembleDebug` 通过，按 Conventional Commits 提交（`feat(memory): ...`、`build: ...`、`ci: ...`）。
- [ ] 8. 一加 13（`100.64.0.10:5555`）安装验证：档位切换与释放后再次识别正常，无 ANR/崩溃（按用户指示暂缓）。
- [ ] 9. `phone-asr-http-server` 合并后，在服务停止释放引擎处调用 `NativeHeapRelease.release()`，与输入法路径一致（随该分支完成）。
