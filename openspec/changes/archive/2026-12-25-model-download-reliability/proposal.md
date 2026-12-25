# Proposal: Model Download Reliability (v0.4.1)

## Why

测试机 A（MIUI 14 / Android 13）真机复现确认了模型下载流程的四个缺陷（复现记录与日志：`docs/internal/repro/model-download-reliability-device-a.md`）：

1. **息屏后下载中断，报 "Unable to resolve host"**：息屏约 30 秒后 MIUI 防火墙对该 uid 下发 `standby-default` 规则（`2026-12-25T20:08:34 Firewall rule changed: 10854-standby-default`），约 6 分钟后升级为 `standby-deny` 并置 `App idle state: true`（`blocked=DOZE|APP_STANDBY`）。下载线程是普通后台线程，被 MIUI 应用待机策略切断网络后 DNS 解析失败，用户点"重试"仍然失败。
2. **中断后无法续传、需整体重下**：`downloadFile` 不检查目标文件是否已完整；`.part` 存在时若服务器忽略 Range（返回 200）会删除 `.part` 从零开始，用户感知为"每次都要重新下载"。
3. **取消要点两次**：`cancel()` 只把 `cancelled` 置真并留在 `jobs` 表里，直到下载线程自己退出才移除；`emit()` 在取消后屏蔽一切进度回调，界面要等下一次 `renderList()` 才恢复，第一次点击看起来没有反应。
4. **确认对话框样式过时**：下载/删除确认用 `AlertDialog.Builder`（直角、无圆角、旧式按钮），与界面其余 Material 3 组件不一致。

## What Changes

- **MODIFIED** `voice-input`/model-manager：下载 MUST 在 `dataSync` 前台服务下运行，息屏/锁屏/切后台不中断；取消 MUST 一次点击生效并立即恢复界面；瞬时网络错误（DNS、连接、超时、TLS、5xx）自动重试最多 3 次（指数退避）；已完整下载的文件再次点击 MUST NOT 重新下载；下载前 MUST 检查可用存储。
- 新增 `ModelDownloadService`（`FOREGROUND_SERVICE_DATA_SYNC`，Android 14+ 合规；minSdk 28 仍声明 `FOREGROUND_SERVICE` 权限以兼容）。
- `ModelDownloadManager`：`cancel()` 立即断开连接并移除任务；`downloadFile` 增加完整文件短路、镜像级重试与瞬时错误判定 `isTransientDownloadError`；`HttpException` 类型化 HTTP 状态码。
- `ModelMarketActivity`：确认对话框改用 `MaterialAlertDialogBuilder`；下载前存储检查（模型体积 + 64 MiB 余量）。
- 新增字符串（四语言同步）：`market_storage_insufficient`、`market_download_channel_name`、`market_download_notification_title`。
- 文档：`docs/internal/repro/model-download-reliability-device-a.md`（复现记录与调研笔记，不入库）、本变更的 design/tasks、`docs/manual-test.md` 增加息屏下载与单次取消用例。

## Impact

- Affected specs: `voice-input`（model-manager 能力：用户主动下载与断点续传、存储空间与离线状态）。
- Affected code: `ModelDownloadManager.kt`、`ModelDownloadService.kt`（新）、`ModelMarketActivity.kt`、`AndroidManifest.xml`、四套 `strings.xml`、新单测 `ModelDownloadManagerTest.kt`。
- 风险：前台服务通知在 Android 14+ 需要 `FOREGROUND_SERVICE_DATA_SYNC` 权限与类型匹配（已声明）；取消后旧线程可能存活数百毫秒（见 design 决策 4）。

## Non-goals

- 不引入 OkHttp/WorkManager 等新依赖；不改变"默认离线、仅用户主动下载时联网"的边界；不做下载队列持久化与开机恢复（`.part` 续传已覆盖用户场景）。