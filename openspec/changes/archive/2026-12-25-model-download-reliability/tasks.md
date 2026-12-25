# Tasks

> 进度更新（2026-12-25）：1.x 复现与调研完成；2.x 代码改动完成并通过单测与 lint；3.x 测试机 A 真机验证全部通过（取消、续传、对话框、息屏下载），记录见 `docs/internal/repro/model-download-reliability-device-a.md`。

## 1. 复现与调研

- [x] 1.1 在测试机 A 上复现四个问题并保存证据（截图、节点清单、logcat、netpolicy、deviceidle）。验证：`docs/internal/repro/model-download-reliability-device-a.md` 每个问题有可重复步骤与日志路径。
- [x] 1.2 调研同类情况（Android 前台服务类型、应用待机网络限制、Material 3 对话框规范、Range 续传行为）并记录来源。验证：调研笔记每条结论附 URL 或代码位置。

## 2. 实现

- [x] 2.1 新增 `ModelDownloadService`（`dataSync` 前台服务 + 低优先级通知），在 `AndroidManifest.xml` 声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC` 权限与服务类型。验证：下载中 `dumpsys activity services` 显示 `isForeground=true`。
- [x] 2.2 `ModelDownloadManager`：`cancel()` 立即移除任务并断开连接；`downloadFile` 增加完整文件短路、最多 3 次瞬时错误重试；`HttpException` 类型化状态码；`requiredSpaceBytes()`。验证：`ModelDownloadManagerTest` 覆盖瞬时/非瞬时错误分类。
- [x] 2.3 `ModelMarketActivity`：`MaterialAlertDialogBuilder` 替换旧式 `AlertDialog`；下载前存储检查。验证：截图确认对话框为 Material 3 样式。
- [x] 2.4 四套 `strings.xml` 新增 `market_storage_insufficient`、`market_download_channel_name`、`market_download_notification_title`。验证：`LocaleResourcesTest` 通过。
- [x] 2.5 运行 `./gradlew --no-daemon test lintDebug assembleDebug`。验证：53 个单测 0 失败；lint 0 错误。

## 3. 真机验证（测试机 A）

- [x] 3.1 一次点击取消：点击"取消"后 0.7 秒内卡片恢复"下载并安装"，`.part` 大小停止增长，前台服务停止。
- [x] 3.2 续传：重新点击下载后 `.part` 从中断字节继续增长，已完成的 `encoder_adaptor.int8.onnx` 未重新下载。
- [x] 3.3 对话框：下载确认框为 Material 3 圆角样式。
- [x] 3.4 息屏下载：下载中途关闭屏幕并保持 7 分钟以上，`.part` 持续增长直至安装完成，logcat 无 `MODEL_DOWNLOAD_FAILED`。（20:39 息屏，20:45:38 安装完成，息屏 387 秒时前台服务仍 `blocked=NONE`，日志 `screenoff_FIX2.txt`）
- [x] 3.5 记录验证结果到复现文档并标注结论（已解决 / 部分解决 / 未解决）。（复现文档 §5.4 已填写，结论：已解决）

## 4. 收尾

- [ ] 4.1 提交到 `fix/model-download-reliability` 分支（Conventional Commits），推送并合并到 `main`。
- [x] 4.2 更新 `CHANGELOG.md` 与 `docs/manual-test.md`（息屏下载、一次取消用例）。
