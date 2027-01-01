# Tasks: remote-asr-service

## 1. OpenSpec

- [x] 1.1 `openspec/changes/remote-asr-service/`（proposal.md、specs/voice-input/remote-asr/spec.md、design.md、tasks.md）
- [x] 1.2 `openspec validate remote-asr-service --strict` 通过

## 2. 设置层

- [x] 2.1 `AppSettings.kt`：新增 `RemoteAsrSettings`（enabled 默认 false、baseUrl、token）与键 `remote_asr_enabled` / `remote_asr_base_url` / `remote_asr_token`，读写函数对齐 `LlmSettings`
- [x] 2.2 `SettingsTransfer.kt`：导出/导入包含远程语音服务设置；`SettingsTransferTest` 覆盖

## 3. 远程客户端

- [x] 3.1 `PcmWav.kt` 新增 `encodeWav(samples: ShortArray): ByteArray`（PCM16/16 kHz/单声道 44 字节头），与 `fromWav` 互为镜像
- [x] 3.2 新建 `RemoteAsrClient.kt`：`buildMultipartBody`、`parseTranscriptionResponse`、错误映射（401→auth_rejected、413/415→server_rejected、400→bad_request、5xx→server_error、超时→timeout、IO→network_error、URL 非法→invalid_url）、30 秒超时、10 MB 上限
- [x] 3.3 纯函数 `VoiceAsrMode.decide`（LocalEngine / RemoteService 分流）

## 4. 输入法服务分流

- [x] 4.1 `VoiceInputMethodService.kt`：`initializeAsr` / `prewarmAsr` / `beginRecording` / `startRecording` / `finishRecognition` 按 `VoiceAsrMode` 分流；远程模式整段录音内存累积，停止后编码上传，`text` 原样上屏；失败走状态行，不上屏不崩溃
- [x] 4.2 日志事件：`REMOTE_ASR_ENABLED host=<host>:<port>`、`REMOTE_ASR_REQUEST bytes=<n>`、`REMOTE_ASR_DONE http=<code> ms=<ms>`、`REMOTE_ASR_FAILED reason=<…>`；不记录音频与文本

## 5. 设置页与资源

- [x] 5.1 `SettingsActivity.kt` + `activity_settings.xml`：「远程语音服务」分区（开关、地址、令牌）；开开关弹 AlertDialog 警告，确认才生效，取消保持关闭，关闭无警告
- [x] 5.2 四语言 strings 同步（values、values-zh、values-ja、values-ko），含远程处理中/失败状态文案
- [x] 5.3 `AndroidManifest.xml` + `res/xml/network_security_config.xml`：明文放行

## 6. 测试

- [x] 6.1 `RemoteAsrClientTest`（JDK `com.sun.net.httpserver.HttpServer`）：请求构造（路径、multipart 边界、Bearer 头、WAV 头）、响应解析（正常/缺字段/非 JSON）、错误映射（401/413/415/5xx/超时/地址非法）
- [x] 6.2 决策单测：开关开启时不走本地模型初始化（`VoiceAsrMode.decide`）
- [x] 6.3 `PcmWavTest` 增补 encode/fromWav 往返

## 7. 文档

- [x] 7.1 `PRIVACY.md`、`app/src/main/assets/legal/privacy_policy.txt`、`README.md`、`README.zh-CN.md`、`docs/architecture.md`、`docs/google-play-listing.md` 同步远程语音服务行为（开启才上传音频；默认离线不变）；保留 "cloud llm refinement"/"云端大模型润色" 关键句，不触发 `LegalAssetsTest` 的 STALE_CLAIMS
- [x] 7.2 strings.xml 中与离线承诺冲突的文案条件化（`about_description`、`permission_explanation`、`llm_enabled_description` 不动语义，按需复核）

## 8. 验证

- [x] 8.1 `./gradlew.bat --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-PvoiceBuildRoot=C:\Users\jaggar\.gradle\build\voxstroke-remote"`：记录退出码、单测数量、lint 末行
- [x] 8.2 提交（feat/docs/test 分组，Conventional Commits），不 push

## 验证记录（2027-01-02，分支 feat/remote-asr-service）

- 命令：`./gradlew.bat --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-PvoiceBuildRoot=<构建目录>"`，退出码 0，`BUILD SUCCESSFUL in 2m`。
- 单测：29 个结果文件合计 185 个用例，0 失败、0 错误、0 跳过（其中 `RemoteAsrClientTest` 16 个、`VoiceAsrModeTest` 7 个）。
- lint：`0 errors, 80 warnings`（`app/reports/lint-results-debug.txt` 末行）。
- 产物：`app-debug.apk` 54,690,630 字节。
- 设备验证未做：任务指派禁止操作设备；合并后在测试机上补做，见主会话记录。
