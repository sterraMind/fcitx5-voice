# Tasks

- [ ] 1. `ModelMarketCatalog` 增加内置模型条目（SenseVoice 2024-07-17、标点模型、Silero VAD），标记 bundled；市场 UI 对 bundled 条目显示「已内置」与「重装/切换」，隐藏删除。验证：市场页截图。
- [ ] 2. `ModelManager` 支持 bundled 条目的重装（删除 assets 副本后从市场重新下载）与状态查询。验证：单测。
- [ ] 3. `release.yml` 双产物构建与上传（带模型 + 不带模型），命名带版本与 `-with-models` 后缀。验证：触发一次手动 dispatch 构建，确认两个资产。
- [ ] 4. `docs/model-packages.md` 增加哈希校验机制章节（来源、时机、复核方式）。
- [ ] 5. 测试机 A 验证：市场显示内置模型、切换/重装可用、下载校验通过；截图入 `docs/internal/`。
- [ ] 6. 测试机 B 仅安装验证。
- [ ] 7. `gradlew --no-daemon test lintDebug assembleDebug` 通过。