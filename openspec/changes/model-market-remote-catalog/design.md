# Design

## Context

现状：`ModelMarketCatalog.kt`（361 行）把 6 个可下载条目（SenseVoice 2025-09、Paraformer 三语、Paraformer 中文优化 2025-10、Whisper Tiny、Whisper Small、FunASR Nano）与 2 个内置条目写死为 Kotlin 常量；`ModelMarketFragment` 直接读常量渲染列表；`ModelDownloadManager` 负责下载与 SHA-256 校验；`ModelManager` 负责安装、删除与回退。项目已有无依赖 JSON 读写器 `Json.kt`（`org.json` 在 JVM 单元测试中被 stub，不可用）。

## Goals / Non-Goals

- Goals：可下载条目出包（远程目录 + 本地缓存）；严格校验与清晰错误状态；JVM 单元测试覆盖解析、缓存与抓取。
- Non-Goals：不改动下载断点续传与哈希校验实现；不引入第三方网络库；不做目录差异增量更新（整份替换即可，文档只有十几 KB）。

## Decisions

1. **目录文档与 schema**：仓库根新增 `catalog/models.json`，schemaVersion 从 1 开始。条目字段与现有 `MarketModel` 一一对应：`id`、`displayName`、`family`（可选，缺省视为不可安装）、`kind`、`languages`、`description`、`descriptionZh`、`sizeBytes`、`license`、`licenseUrl`、`sourceUrl`、`downloadUrl`（可选）、`tags`、`minAppVersionCode`（可选，缺省 0 表示不限制）、`files[]`（`key`、`relativePath`、`urls[]`、`sizeBytes`、`sha256`）。`sizeBytes` 必须等于文件体积之和（延续现有测试不变量）。未知顶层/条目字段忽略（向前兼容，新增字段走 schemaVersion 升级流程）。
2. **解析器**：新建 `ModelMarketCatalogParser`，用项目自带 `Json` 严格解析，纯 JVM 可测。顶层 `schemaVersion` 不支持、`catalogVersion`/`updatedAt`/`models` 缺失或类型不对 → `CatalogRejectException` 整份拒绝；条目级校验失败（id 格式、sha256 格式、非 https 下载地址、体积不一致、family 未知、files 为空等）只丢弃该条目并记录 id。重复 id 丢弃后者。远程目录条目必须每个文件至少一个 https 下载地址，因此远程条目不可能伪装成内置条目（内置条目的特征是文件无下载地址）。
3. **缓存**：`ModelMarketCatalogStore`，目录 `files/model_market/`，两文件：`catalog.json`（原始文档）与 `catalog.meta.json`（`{url, fetchedAtEpochMs, catalogVersion}`，经 `Json.stringify`）。写入走临时文件 + 重命名；meta 是提交标记。`load(url)` 只在 meta.url 与当前地址一致时返回，地址切换后旧缓存自动失效。构造函数接收 `File`，JVM 可测。
4. **抓取与刷新**：`ModelMarketCatalogFetcher` 用 `HttpURLConnection`（GET、15s 连接/30s 读取超时、UA `Voxstroke-ModelMarket`、响应上限 4 MiB、非 2xx 抛 `ModelDownloadManager.HttpException`），纯 JVM 可测（测试用 `com.sun.net.httpserver.HttpServer`）。`ModelMarketCatalogRefresher.refresh(url, now)` 编排：抓取 → 解析 → 成功才写缓存；返回 Success / Rejected（整份拒绝，缓存不动）/ Failed（网络错误，缓存不动）。
5. **目录地址与覆盖入口**：默认地址 `https://raw.githubusercontent.com/sterraMind/voxstroke/main/catalog/models.json` 作为 `ModelMarketCatalog.DEFAULT_CATALOG_URL` 常量；覆盖值存 `AppSettings.KEY_MARKET_CATALOG_URL`。覆盖入口放在模型市场页底部「目录来源」分区（两个宿主共用该 fragment：设置页第三个标签页与独立 `ModelMarketActivity`），不占设置主页面空间；覆盖值允许 http（局域网镜像/本机测试需要 http），默认地址保持 https。
6. **Fragment 状态与错误态**：`onResume` 与 `refreshIfShown()`（标签页切换）触发：有缓存先渲染缓存（状态行显示缓存抓取时间），随后后台刷新；成功后替换列表、覆写缓存并显示文档 `updatedAt`。刷新失败时保留当前列表并在状态行提示；没有缓存且失败 → 状态行显示「无法获取模型列表」（含原因）+「重试」按钮，可下载区为空。内置条目在任何状态下都渲染。刷新进行中禁用「刷新」按钮并防并发重入。日志只记事件与条目 id（`CATALOG_UPDATED`、`CATALOG_REJECTED`、`CATALOG_FETCH_FAILED`、`CATALOG_ENTRY_DROPPED`），不记响应内容。
7. **minAppVersionCode**：解析进 `MarketModel`（新增字段，缺省 0）；列表渲染时过滤掉要求更高应用版本的条目。不参与下载校验。

## Risks / Trade-offs

- GitHub raw 地址在部分网络不可达：提供设置覆盖入口可指向镜像；错误状态给出重试入口，不阻塞内置模型使用。
- 整份替换而非增量：目录体积小（当前约 15 KB），每次打开/刷新抓一次整份文档成本可忽略。
- 缓存两文件非事务：极端情况下 document 与 meta 新旧不一致；文档每次加载都会完整重新校验且 meta.url 不匹配即失效，影响仅限抓取时间显示，可接受。
- 允许 http 覆盖地址削弱了默认路径的传输安全性：默认地址保持 https，覆盖入口文案与 design 记录风险由使用者承担（用于测试与内网镜像）。
- JVM 单元测试覆盖解析/缓存/抓取编排；Fragment 的 UI 状态机不进单测（Android 类型），靠真机验收补足。
