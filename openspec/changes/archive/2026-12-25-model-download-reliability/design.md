# Design: Model Download Reliability

## Context

下载链路由 `ModelDownloadManager.download()` 在一个普通 `Thread` 里执行 `HttpURLConnection` 流式读取，界面由 `ModelMarketActivity` 通过 `onProgress` 回调重绘卡片。复现（测试机 A / MIUI 14 / Android 13，见 `docs/internal/repro/model-download-reliability-device-a.md`）确认了四个缺陷的根因：

| # | 现象 | 根因（证据） |
|---|------|-------------|
| 1 | 息屏约 6 分钟后下载停止，重试报 `Unable to resolve host "hf-mirror.com": No address associated with hostname` | MIUI 对后台 uid 施加应用待机防火墙：息屏 30 秒内 `Firewall rule changed: 10854-standby-default`，约 6 分钟后 `Firewall rule changed: 10854-standby-deny` + `App idle state of uid 10854: true` + `blocked_state={blocked=DOZE\|APP_STANDBY}`。普通后台线程没有前台服务，不在 Doze/待机白名单内，DNS 与连接被内核 netd 防火墙丢弃。 |
| 2 | 中断后"无法续传"，每次都从头下载 | `downloadFile` 不检查目标文件是否已完整；多文件模型里已完成的文件在重试时也会重新下载。`.part` 续传本身可用（Range 206），但镜像切换或服务器忽略 Range 时删除 `.part`。 |
| 3 | 取消需要点两次 | `cancel()` 只置 `cancelled=true` 并保留在 `jobs` 表；`emit()` 对已取消任务屏蔽全部进度，线程退出后也没有任何回调；`renderList()` 只在后续事件到来时才重绘。 |
| 4 | 对话框样式过时 | `androidx.appcompat.app.AlertDialog.Builder` 在 Material3 主题下退化为直角旧式对话框；其余界面已使用 Material 3 组件。 |

调研来源（可追溯）：
- Android 官方文档 `developer.android.com/develop/background-work/services/fgs/service-types`：长时传输必须使用 `dataSync` 类型前台服务，Android 14+ 须声明 `FOREGROUND_SERVICE_DATA_SYNC` 权限与 `foregroundServiceType="dataSync"`。
- Android 官方文档 `developer.android.com/topic/performance/appstandby`：应用待机会限制网络访问；持有前台服务的应用属于 active 桶。
- Material Components 文档 `material-components-android/docs/components/Dialog.md`：Material 主题下应使用 `MaterialAlertDialogBuilder`。
- sherpa-onnx / FunASR 模型发布页：HuggingFace 与 hf-mirror 均支持 `Range` 请求（实测 HTTP 206）。

## Goals / Non-Goals

**Goals**
- 息屏、锁屏、切后台时下载继续；瞬时网络错误自动恢复；用户看到的前台通知说明正在下载。
- 一次点击即取消，界面立即恢复，后台线程立即停止。
- 已完整文件不重复下载；`.part` 续传保留。
- 下载前检查存储空间。
- 对话框与其余界面一致的 Material 3 外观。

**Non-Goals**
- 不引入 WorkManager/OkHttp；不做下载队列持久化；不改变"仅用户主动下载时联网"的边界。

## Decisions

### 决策 1：下载在 `dataSync` 前台服务下运行（而不是 WorkManager）

`ModelDownloadService` 用 `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)`，通知为低优先级通道（`IMPORTANCE_LOW`，无声音）。选择前台服务而非 WorkManager 的原因：(a) WorkManager 的后台约束在 MIUI 上同样会被待机策略延迟，而前台服务是 Android 官方定义的"用户可感知的长时传输"通道，MIUI 的省电策略对其放行；(b) 不引入新依赖，保持 APK 体积与依赖面不变；(c) 下载线程已经在 `ModelDownloadManager` 内，只需在计数从 0→1 时启动、回落到 0 时停止服务。

服务启动失败（例如 Android 14+ 的前台服务启动限制）不阻断下载：`runCatching` 记录 `MODEL_DOWNLOAD_SERVICE_START_FAILED` 后继续在线程里下载。

### 决策 2：取消 = 立即移出任务表 + 断开连接

`cancel()` 改为 `jobs.remove(modelId)` 后 `job.connection?.disconnect()`。这样：
- `isDownloading()` 立即为 false，`renderList()` 把卡片恢复为"下载并安装"；
- 阻塞在 `input.read()` 的线程因连接被关闭而立刻抛出 `IOException`，循环退出；
- 线程退出后 `finally` 里的 `jobs.remove(id, job)` 对已移除的任务是空操作，不会误删新的任务。

取舍：取消后旧线程可能存活数百毫秒，此时用户若立刻再次点下载，新旧线程会短暂共写同一个 `.part`。SHA-256 校验在 `downloadOnce` 末尾兜底，不匹配则删除重下；`existing > 0 && !resuming` 分支也保证服务器返回 200 时从零覆盖。

### 决策 3：瞬时错误重试与完整文件短路

`downloadFile` 拆成重试外壳 + `downloadOnce`（单轮镜像循环）。重试外壳最多 `MAX_ATTEMPTS=3` 次，退避 `3s × attempt`，只对 `isTransientDownloadError` 为真的错误重试：`UnknownHostException`、`ConnectException`、`SocketTimeoutException`、`SocketException`、`InterruptedIOException`、`SSLException`、`HttpException(5xx)`。校验和不匹配、4xx、`IllegalStateException` 不重试，避免浪费流量。

完整文件短路：`target` 已存在且 SHA-256 匹配时直接返回，多文件模型重试时只补缺失文件。

### 决策 4：对话框使用 `MaterialAlertDialogBuilder`

两处确认框（下载确认、删除确认）改为 `com.google.android.material.dialog.MaterialAlertDialogBuilder`，自动获得 Material 3 的圆角、配色与按钮样式，并跟随应用的 DayNight 主题。

### 决策 5：存储检查放在下载入口

`ModelDownloadManager.requiredSpaceBytes(model)` = 模型体积 + 64 MiB 余量；`ModelMarketActivity.startDownload()` 用 `StatFs.availableBytes` 比较，不足时 Toast 提示需要与剩余空间，不发起任何网络请求。

## Risks / Trade-offs

- 前台服务通知对用户可见（这是 Android 要求的）；使用低优先级通道避免打扰。
- `FOREGROUND_SERVICE_DATA_SYNC` 在 Android 14+ 有 6 小时配额，模型下载远低于此限制。
- MIUI 个别版本可能仍需用户在"省电策略"中设为"无限制"才能在息屏下保持前台服务；文档 `docs/manual-test.md` 记录该步骤作为对照。

## Migration Plan

纯增量变更：新增服务与权限、修改下载管理器与对话框，无数据迁移。已安装模型与 `.part` 文件保持兼容。

## Open Questions

- 是否需要在通知上显示实时进度（当前只在卡片上显示）。首版不做，待用户反馈。
