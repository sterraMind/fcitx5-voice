# Proposal: asset-direct-model-loading

## Why

用户指出当前"把内置模型从 APK assets 复制到 filesDir 再加载"的设计是错误的：

- 内置模型（SenseVoice int8 约 238 MB、tokens、silero_vad、标点模型）在首次使用时被完整复制到 `filesDir/models/<id>`，磁盘占用直接翻倍（APK 内一份 + 私有目录一份）。
- 复制引入 staging 目录、原子替换、失败回滚等额外复杂度，而这些复杂度没有换来任何收益。
- sherpa-onnx v1.13.8 原生支持通过 `AssetManager` 直读资产：`OfflineRecognizer(AssetManager, OfflineRecognizerConfig)`、`OfflinePunctuation(AssetManager, OfflinePunctuationConfig)`、`Vad(AssetManager, VadModelConfig)` 三个构造函数均存在（已用 javap 核实 `com.k2fsa.sherpa.onnx` 包字节码）；官方 `jni/offline-recognizer.cc` 的 `newFromAsset` 使用 `AAssetManager_fromJava` + `new OfflineRecognizer(mgr, config)`；`csrc/file-utils.cc` 的 `ReadFile(AAssetManager*, filename)` 使用 `AAssetManager_open(mgr, filename, AASSET_MODE_BUFFER)` + `AAsset_getBuffer`。
- `app/build.gradle.kts` 已配置 `androidResources { noCompress += "onnx" }`，`.onnx` 文件在 APK 内保持未压缩，可被直接读取而无需先解压复制。

## What Changes

- 内置模型不再复制到私有目录：推理引擎（VAD、识别器、标点）改为通过 `AssetManager` 直读 APK assets。
- `ModelManager` 删除 `installBundled` 复制路径；`resolve` 对内置模型返回相对 assets 根目录的路径并携带 `assetRoot` 标记；`ResolvedModel` 新增 `assetRoot: String?` 字段。
- 内置模型校验改为流式读取 assets 计算 SHA-256，与模型清单中的校验和比对；校验结果按应用版本号与资产路径集合缓存到 SharedPreferences，避免每次初始化都重读全部模型文件（约 313 MB）。
- 内置模型拒绝卸载：其文件位于 APK 内，无法单独删除。
- 语音面板新增的设置按钮绑定点击事件，打开应用设置页（按钮本身由 voice-panel-settings-entry 变更提供，本变更只接线）。

## Impact

- Affected specs: `asset-direct-model-loading`（新增能力）
- Affected code:
  - `app/src/main/java/io/github/sterramind/voxstroke/ModelManager.kt`
  - `app/src/main/java/io/github/sterramind/voxstroke/SherpaAsrEngine.kt`
  - `app/src/main/java/io/github/sterramind/voxstroke/PunctuationProcessor.kt`
  - `app/src/main/java/io/github/sterramind/voxstroke/VoiceInputMethodService.kt`
  - `app/src/debug/java/io/github/sterramind/voxstroke/ModelSelfTestActivity.kt`（调试自检入口同步传参）
  - 新增纯 JVM 单元测试 `app/src/test/java/io/github/sterramind/voxstroke/ModelAssetResolutionTest.kt`
- 风险与缓解：
  - 应用升级后首次初始化需完整读取一次内置模型资产做校验（约 313 MB，后台线程执行）；校验结果按版本缓存，后续初始化不再重读。
  - 旧版本复制到 `filesDir/models/<id>` 的内置模型副本成为孤儿文件，本变更不做自动清理（非目标）；不影响功能正确性。
  - QNN 上下文二进制检测对资产相对路径自动判定为不可用并回退 CPU，与现状一致（内置模型本就使用 CPU 推理）。
- 关联变更：语音面板设置按钮的 UI 由 `voice-panel-settings-entry` 变更提供，本变更只负责点击接线。