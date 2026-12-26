# Proposal

## Why

三个相关诉求一次解决：安装包内置的模型（SenseVoice、标点模型、VAD）要在模型市场里作为可管理条目出现；发布时同时提供「内置模型」与「不内置模型」两个 APK；下载哈希校验机制对外说明清楚。

## What Changes

- 模型市场目录合并内置模型：`ModelMarketCatalog` 增加内置模型条目（标记 `bundled=true`），市场页对已内置模型显示「已内置 / 切换为当前模型 / 重装」，与下载模型统一管理；内置模型不可删除（删除按钮隐藏或置灰并提示）。
- 发布双版本：release workflow 产出 `*-with-models.apk`（`-PbundleModelsInRelease=true`）与 `*.apk`（不内置，约 30MB）两个产物；Play 商店只上传不带模型版本。
- 哈希校验说明写入 `docs/model-packages.md`：编目时计算并固定 SHA-256，下载后逐文件校验，不匹配删除重下；上游文件更新时重新编目。

## Impact

- `ModelMarketCatalog.kt`、`ModelMarketActivity.kt`、`ModelManager.kt`（bundled 条目管理）、`.github/workflows/release.yml`、`docs/model-packages.md`。
- 行为变化：市场条目增加内置模型；发布产物从 1 个变 2 个。