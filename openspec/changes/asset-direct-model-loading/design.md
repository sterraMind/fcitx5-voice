# Design: asset-direct-model-loading

## 背景

内置模型此前走"APK assets → 复制到 `filesDir/models/<id>` → 以文件绝对路径加载"的路线。本变更改为 sherpa-onnx 官方支持的 AssetManager 直读路线，复制路径整体删除。

## 决策

### 决策 1：AssetManager 直读，不再复制

- `OfflineRecognizer(AssetManager, OfflineRecognizerConfig)`、`OfflinePunctuation(AssetManager, OfflinePunctuationConfig)`、`Vad(AssetManager, VadModelConfig)` 三个构造函数在 sherpa-onnx v1.13.8 的 `com.k2fsa.sherpa.onnx` 包中均已存在（javap 核实），且 assetManager 参数带默认值，旧调用 `Vad(config = ...)`、`OfflineRecognizer(config = ...)`、`OfflinePunctuation(assetManager = null, ...)` 保持兼容。
- `app/build.gradle.kts` 的 `androidResources { noCompress += "onnx" }` 保证 `.onnx` 在 APK 内未压缩，`AAssetManager_open(..., AASSET_MODE_BUFFER)` 可直接映射读取。
- 备选方案（保留复制、仅缩短路径等）被否决：复制本身就是用户指出的错误设计，且翻倍磁盘占用。

### 决策 2：`ResolvedModel.assetRoot` 区分两种路径语义

- `ResolvedModel` 新增 `assetRoot: String? = null`。`assetRoot != null` 时 `files` 中的值是**相对 assets 根目录**的路径（如 `models/sensevoice/model.int8.onnx`，无前导 `/`），不是文件系统路径。
- 路径拼接由纯函数 `ModelAssetPaths.relativePath(assetDir, relativePath)` 完成，放在 `ModelManager.kt` 内（与 `ModelChecksum` 同文件先例），不依赖 Android 类型，纯 JVM 单测可直接覆盖。
- 引擎侧以 `useAssetManager = assetManager != null && model.assetRoot != null` 为分支条件：为 true 时用 `Vad(assetManager, config)`、`OfflineRecognizer(assetManager, config)`；否则保持原文件路径构造。asset 模式下禁止对 `files` 值调用 `File(...).isFile` 之类的文件系统校验（tokenizerDirectory 在 asset 模式改为字符串截取父目录）。
- `InferenceProvider.resolve` 不改：资产相对路径在 `File(path).isFile` 检查下自然判定无 QNN 上下文二进制，回退 CPU，行为与内置模型现状一致。

### 决策 3：校验缓存按版本号 + 资产路径集合失效

- 新增 `ModelChecksum.sha256(InputStream)`：流式计算，空流（0 字节）返回 null，天然覆盖"文件长度检查"；`ModelChecksum.matches(InputStream, String?)` 在期望值为 null 时只要求非空。
- `ModelManager.verifyAssets(definition)`：逐个 `context.assets.open("$assetDir/$relativePath")` 流式校验 SHA-256，全部通过才把结果写入 SharedPreferences。
- 缓存键：`asset_checksum_verified_v<longVersionCode>_<id>_<排序后的资产路径集合>`，存于 SharedPreferences 文件 `model_asset_verification`。版本号取 `context.applicationInfo.longVersionCode`（API 28+，minSdk 28 满足；避免 `getPackageInfo(String, Int)` 的弃用告警）。应用升级或内置资产清单变化时键自然失效，触发重新校验。
- 缓存命中时 `verifyAssets` 只做一次 SharedPreferences 读取，避免每次 `initializeAsr` 都重读约 313 MB 资产。

### 决策 4：内置模型卸载拒绝而非静默忽略

- `uninstall(id)` 对内置模型 id 抛 `IllegalArgumentException`。理由：静默忽略会让设置页弹出"已卸载"的假成功提示；抛异常时 `SettingsActivity` 的 `runCatching` 只记录日志、不弹成功 Toast，行为诚实。市场模型的下载/删除流程（`ModelDownloadManager`、`ModelMarketActivity`）只操作 `filesDir` 下的模型 id，与内置 id 无交集，不受影响。

### 决策 5：构造函数兼容性

- `SherpaAsrEngine` 新增第 5 个参数 `assetManager: AssetManager? = null`，第 4 个参数仍是 `nativeLibraryDir`，`ModelSelfTestActivity` 原有 4 参调用形式不变（该调试入口补传 `assets` 以保持内置模型自检可用）。
- `PunctuationProcessor` 新增第 2 个参数 `assetManager: AssetManager? = null`，测试中 `PunctuationProcessor("")` 的既有写法继续编译。
- `VoiceInputMethodService.initializeAsr` 无条件传 `assets`，由引擎内部按 `assetRoot` 决定是否启用 asset 模式；`PunctuationProcessor` 的 assetManager 按 `punctuationModel.assetRoot?.let { assets }` 传入，文件模式下仍为 null。

## 兼容性与迁移

- 旧版本复制到 `filesDir/models/<id>` 的内置模型副本成为孤儿文件，本变更不做自动清理（非目标，避免引入额外删除逻辑）；自定义模型导入/下载/卸载流程完全不变。
- 市场目录中 id 以 `-20250909` 等后缀区分的下载版与内置 `sensevoice-zh-en-ja-ko-yue-int8` 并存，互不影响。

## 验证策略

- 纯 JVM 单测 `ModelAssetResolutionTest`：路径映射（含无前导 `/`、不越出 assetDir）、`ResolvedModel.assetRoot` 默认值、`ModelChecksum` 已知向量（"abc" 的 SHA-256）、空流判 null、`matches` 正反向。
- 编码与单测任务在本变更 tasks.md 中勾选；gradle 构建与真机验证（首次校验耗时、缓存命中不重读、切换模型、标点开关、卸载拒绝提示）由主 Agent 统一执行。