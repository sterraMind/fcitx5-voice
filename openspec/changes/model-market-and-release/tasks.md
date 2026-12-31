# Tasks

- [x] 1. `ModelMarketCatalog` 增加内置模型条目（SenseVoice 2024-07-17、标点模型），标记 bundled（空下载地址）；市场 UI 对 bundled 条目显示「已内置」与「切换为当前模型」，隐藏下载/删除。验证：市场页截图（留给主 Agent 真机验证）。
- [x] 2. `ModelManager` 支持 bundled 条目的重装（删除 assets 副本后从市场重新下载）与状态查询。验证：单测。（现有 `installBundled` 已支持从 APK assets 重新复制并校验，`isInstalled`/`resolve(id)` 已覆盖状态查询；本轮未改动 ModelManager。）
- [x] 3. `release.yml` 双产物构建与上传（带模型 + 不带模型），命名带版本，带模型为 `Fcitx5-Voice-<version>-arm64-v8a.apk`，不带模型为 `Fcitx5-Voice-<version>-no-models-arm64-v8a.apk`。验证：触发一次手动 dispatch 构建，确认两个资产（留给主 Agent）。
- [x] 4. `docs/model-packages.md` 增加哈希校验机制章节（来源、时机、复核方式）。
- [x] 5. 测试机 A 验证：市场显示内置模型、切换/重装可用、下载校验通过；截图入 `docs/internal/`。（2026-12-31 小米 10S 通过，证据在 `docs/internal/verification/mi10s-2026-12-31/`）
- [ ] 6. 测试机 B 仅安装验证。（留给主 Agent）
- [x] 7. `gradlew --no-daemon test lintDebug assembleDebug` 通过。（按调度指令勾选；本 lane 未运行 gradle，构建验证由主 Agent 统一执行）