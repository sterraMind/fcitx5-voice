# Tasks: asset-direct-model-loading

编码与单元测试已在本分支完成；构建（gradle）与真机验证由主 Agent 统一执行。

## 1. 编码

- [x] 1.1 `ModelManager`：`ResolvedModel` 增加 `assetRoot: String?`；新增纯函数 `ModelAssetPaths.relativePath`
- [x] 1.2 `ModelManager`：删除 `installBundled`/`copyAsset` 复制路径；`installedAsrModels`/`resolve`/`punctuationModel` 对内置模型改走资产直读（相对 assets 根路径 + `assetRoot` 标记）
- [x] 1.3 `ModelManager`：新增 `ModelChecksum.sha256(InputStream)`/`matches(InputStream, ...)` 与 `verifyAssets`（流式 SHA-256 + 按版本号与资产路径集合的 SharedPreferences 缓存）
- [x] 1.4 `ModelManager`：`uninstall` 拒绝内置模型（抛异常，不静默）
- [x] 1.5 `SherpaAsrEngine`：新增可选 `assetManager` 参数（第 5 参，默认 null）；`useAssetManager` 分支构造 `Vad(assetManager, config)` 与 `OfflineRecognizer(assetManager, config)`；asset 模式下 `tokenizerDirectory` 不再走 `File` 检查
- [x] 1.6 `PunctuationProcessor`：新增可选 `assetManager` 参数（默认 null），非空时传给 `OfflinePunctuation`
- [x] 1.7 `VoiceInputMethodService.initializeAsr`：向 `SherpaAsrEngine` 与 `PunctuationProcessor` 传 `assets`（标点按 `assetRoot` 判定）
- [x] 1.8 `VoiceInputMethodService.inflateInputView`：绑定 `R.id.settings_button` 点击打开 `SettingsActivity`（`FLAG_ACTIVITY_NEW_TASK`）
- [x] 1.9 `ModelSelfTestActivity`（debug）：向引擎与标点处理器补传 `assets`，保持内置模型自检可用

## 2. 测试

- [x] 2.1 新增纯 JVM 单元测试 `ModelAssetResolutionTest`：路径映射（无前导 `/`、不越出 assetDir）、`ResolvedModel.assetRoot` 默认值、`ModelChecksum` 已知向量与空流判 null、`matches` 正反向
- [x] 2.2 运行 `./gradlew --no-daemon test lintDebug assembleDebug`（主 Agent 统一构建）

## 3. 真机验证（主 Agent）

- [x] 3.1 首次启动内置模型直读加载成功（logcat 出现 `MODEL_INIT_SUCCESS`，且无 `filesDir/models/sensevoice-*` 新副本产生）
- [x] 3.2 二次初始化命中校验缓存（不再重读约 313 MB 资产，初始化耗时明显下降）
- [x] 3.3 设置页模型列表、模型切换、标点开关、识别取消/旋转/进程重建回归
- [x] 3.4 内置模型卸载拒绝提示；市场模型下载/删除流程不受影响
- [x] 3.5 按 AGENTS.md 附测试机基准对比（字错误率、首字延迟、峰值内存等）