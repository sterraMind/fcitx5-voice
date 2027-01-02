# Tasks

- [x] 1. 新增仓库目录文件 `catalog/models.json`（schemaVersion 1，6 个可下载条目，字段与原写死条目一一对应），并以脚本核对 SHA-256 与体积值和原代码完全一致。验证：解析不变量测试。
- [x] 2. `ModelMarketTypes.kt` 的 `MarketModel` 新增 `minAppVersionCode`（缺省 0）；新建 `ModelMarketCatalogParser`（`Json` 严格解析、整份拒绝与条目丢弃）。验证：编译通过。
- [x] 3. 新建 `ModelMarketCatalogStore`（`files/model_market/` 两文件缓存、meta 记录 url 与抓取时间、临时文件加重命名写入）与 `ModelMarketCatalogFetcher`/`ModelMarketCatalogRefresher`（HttpURLConnection 抓取、4 MiB 上限、非 2xx 报错、编排成功才写缓存）。验证：编译通过。
- [x] 4. `ModelMarketCatalog.kt` 移除写死的可下载条目，保留内置条目与 `DEFAULT_CATALOG_URL`；`AppSettings` 新增 `KEY_MARKET_CATALOG_URL` 与读写。验证：编译通过。
- [x] 5. `ModelMarketFragment` 接入：onResume/refreshIfShown 先缓存后刷新、手动「刷新」、无缓存失败错误状态与「重试」、目录来源覆盖入口、`minAppVersionCode` 过滤、事件日志；`fragment_model_market.xml` 增加状态行、刷新与重试按钮、目录来源分区。验证：编译通过。
- [x] 6. 四语言 strings 同步（market_catalog_* 共 15 个新键）。验证：`LocaleResourcesTest`。
- [x] 7. 单元测试：目录解析/校验（合法文档、schemaVersion 不支持、缺顶层字段、单条目非法被丢弃、重复 id、未知字段容忍）、缓存往返/地址绑定/损坏缓存、抓取器与刷新编排用 `com.sun.net.httpserver.HttpServer` 起本地服务（200/404/500/超限/整份拒绝后缓存保留）、仓库 `catalog/models.json` 解析不变量、内置条目仍显示且不带下载地址。验证：`:app:testDebugUnitTest`。
- [x] 8. 运行 `openspec validate model-market-remote-catalog --strict`、`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。
- [x] 9. 公开文档同步：`docs/architecture.md`、`README.md`、`README.zh-CN.md` 更新模型市场数据来源描述。
- [ ] 10. 真机验证（待测试机空闲后由主会话执行）：首次安装无网络打开模型市场显示错误状态与重试；联网后刷新成功并写缓存；断网重开显示缓存；改目录地址后按新地址刷新；远程目录加坏条目只丢该条目。

## 验证记录

- 命令：`JAVA_HOME=C:/Users/jaggar/AppData/Local/scoop/apps/zulu21-jdk/current ./gradlew.bat --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-PvoiceBuildRoot=C:\Users\jaggar\.gradle\build\voxstroke-market"`
- 退出码：0（`BUILD SUCCESSFUL in 6m 7s`）。
- 单元测试：191 个用例，0 失败、0 错误、0 跳过（汇总自 `C:\Users\jaggar\.gradle\build\voxstroke-market\app\test-results\testDebugUnitTest\*.xml`）。
- Lint：`0 errors, 79 warnings`（`C:\Users\jaggar\.gradle\build\voxstroke-market\app\reports\lint-results-debug.txt` 末行）。
- APK：`app\outputs\apk\debug\app-debug.apk` 共 54,685,314 字节。
- OpenSpec：`openspec validate model-market-remote-catalog --strict` 输出 `Change 'model-market-remote-catalog' is valid`，退出码 0。
- 设备验证（任务 10）尚未执行。
