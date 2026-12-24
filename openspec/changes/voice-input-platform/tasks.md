# Tasks

> 进度更新（2026-12-24）：1.1、1.2 已完成；1.3 已完成包名与 README 改名，但 `privacy_policy.txt` 和 `SettingsActivity.kt` 中的项目主页链接仍指向 `stormrise/fcitx5-sensevoice`，需要改为 `sterraMind/fcitx5-voice` 后重新构建验证。3.3、3.5 的 Android 本地导入、切换与删除已实现并在测试机 A 上通过，Rust 模型清单、下载任务与仪器测试未做。4.3 已接入 sherpa-onnx CT-Transformer 标点，模型清单驱动的伴随标点未做。7.3 的单元测试、lint 与 debug 构建已通过，release 签名、APK 去模型权重和 cargo 检查未做。

## 1. 调研收尾与仓库治理

- [x] 1.1 汇总市场竞品与技术可行性调研，核对许可证、模型来源、Rust 推理后端和 Android 设备限制，并将确定结论写入 `docs/internal/research/` 与公开文档。验证：`tech-feasibility.md`、`upstream-repo-audit.md`、市场调研与 `requirements-review.md` 的事实一致；更新 `design.md` 与相关 spec；运行 `openspec validate voice-input-platform --strict` 通过。
- [x] 1.2 将仓库初始化为独立新仓库，保留上游提交历史并设置 `upstream` 远程，确认 `LICENSE`、`NOTICE`、`THIRD_PARTY_NOTICES.md` 保留完整。验证：`git log --oneline` 包含上游提交；`git remote -v` 同时包含 `origin` 与 `upstream`；许可证检查脚本通过。
- [ ] 1.3 将应用名称、应用标识与包名替换为 `Fcitx5 Voice` 与 `org.fcitx.fcitx5.android.voice`，移除上游品牌文案，更新 README、隐私说明与发布检查表中的应用标识。验证：`rg "fcitx5sensevoice|fcitx5-sensevoice" app docs README.md` 仅在归属说明中命中；`./gradlew --no-daemon assembleDebug` 通过；安装包 `applicationId` 为 `org.fcitx.fcitx5.android.voice`。
- [ ] 1.4 建立 `core/` Rust 工作区并配置 CI：格式检查、Clippy、单元测试、Android arm64 交叉构建检查与 OpenSpec 校验。验证：`cargo fmt --all -- --check`、`cargo clippy --workspace --all-targets -- -D warnings`、`cargo test --workspace` 全部通过；CI 工作流在测试分支通过。

## 2. Rust 核心与跨语言边界

- [ ] 2.1 在 `core/crates/voice-core` 定义会话、录音代次、识别任务、事件、错误类型与取消令牌，补齐状态转换测试。验证：`cargo test -p voice-core` 覆盖开始、分段、提交、取消、失焦、超时、重复取消与进程重建。
- [ ] 2.2 在 `core/crates/voice-audio` 移植 PCM 处理、滑动窗口缓冲、Silero VAD 端点状态机与音频电平计算，保持纯逻辑可测试。验证：`cargo test -p voice-audio` 覆盖静音、短语音、连续语音、30 秒回退、极端电平和缓冲区边界。
- [ ] 2.3 建立 `core/crates/voice-bindings` 的稳定 JNI/C ABI 跨语言接口，暴露开始会话、送入 PCM、停止、取消、安装模型、查询模型与错误回调，保证回调线程与主线程分离。验证：Rust 接口测试与 Android 仪器测试或最小示例应用通过；连续 1000 次 PCM 调用无崩溃与泄漏。
- [ ] 2.4 增加 `core/crates/voice-cli` 桌面命令行识别与基准命令，能够加载模型包、读取 WAV 或 PCM 文件、输出转写结果与 JSON 指标。验证：`cargo run -p voice-cli -- --help` 正常；使用固定样例输出 JSON，字段与 benchmark 规范一致。
- [ ] 2.5 在 Android 工程接入 JNI/C ABI 绑定并开启最小构建验证，确认 arm64-v8a 产物包含 Rust 动态库、sherpa-onnx C API 库与 ONNX Runtime 库且 ABI 不变。验证：`./gradlew --no-daemon assembleDebug` 成功；`unzip -l app/build/outputs/apk/debug/app-debug.apk | rg "lib/arm64-v8a"` 包含 `libsherpa-onnx-c-api.so`、`libonnxruntime.so` 与 Rust 动态库。

## 3. 模型包、模型清单与模型管理器

- [ ] 3.1 在 `core/crates/voice-model` 定义模型清单 schema 与解析器，支持 ID、版本、模型族、语言、方言、体积、质量与速度标签、许可证、来源、文件校验和、标点能力。验证：`cargo test -p voice-model` 覆盖合法清单、缺失字段、非法哈希、路径穿越与版本比较。
- [ ] 3.2 实现模型包校验与原子安装：临时目录解压或复制、逐文件 SHA-256 校验、安装索引写入、失败清理与回滚、删除已安装模型。验证：单元测试覆盖损坏包、重复安装、升级、删除、并发安装与磁盘不足；中断后不留下半安装目录。
- [ ] 3.3 实现 Android 模型管理器界面与状态展示：可用模型列表、已安装模型、当前默认模型、语言与方言标签、体积、质量与速度提示、许可证来源与确认状态。验证：界面测试或仪器测试覆盖空列表、已安装、下载中、校验失败、许可证待确认和存储不足状态。
- [ ] 3.4 实现 Android 下载任务：仅用户主动触发，支持 HTTP Range 续传、暂停、重试、存储空间检查、前台通知与进程被杀后恢复，下载完成后交给 Rust 校验安装。验证：模拟服务器测试覆盖完整下载、断点续传、校验失败重试、取消与恢复；下载前不发起网络请求。
- [ ] 3.5 实现本地模型导入、更新、删除与默认模型切换；校验失败或许可证缺失时阻止安装并展示原因。验证：仪器测试或手工矩阵覆盖本地文件导入、非法包拒绝、许可证未确认拒绝、升级后旧版本清理与新版本可用。
- [ ] 3.6 建立仓库内只读模型目录与模型许可证清单，APK 不打包任何模型权重。验证：`unzip -l app/build/outputs/apk/debug/app-debug.apk | rg "\.onnx|sensevoice_models"` 无模型权重；模型目录清单通过 schema 校验；许可证清单包含每个模型与伴随标点模型的来源、权重许可与限制；微调衍生权重单独记录原始模型许可；第三方代码清单不含 GPL-3.0 等与项目许可不兼容的代码。

## 4. 识别流水线、自动标点与语言支持

- [ ] 4.1 接入 sherpa-onnx 官方 Rust crate 的 CPU 后端并完成一次设备端识别，将构建命令、库版本、加载耗时与单次识别耗时写入技术调研文档。验证：在 测试机 B 上通过最小应用或 `adb` 触发识别，日志记录模型 ID、后端、加载耗时与单次识别耗时；CPU 路径可用。
- [ ] 4.2 实现识别流水线：PCM 分帧进入 VAD，语音段送入语音识别，结果执行文本规范化与标点处理，再提交给 Kotlin 回调。验证：核心单测覆盖静音无提交、单段提交、多段按顺序提交、取消丢弃、30 秒回退、模型错误回到错误状态。
- [ ] 4.3 接入自动标点：优先使用模型内置标点，缺少内置标点的模型加载清单声明的伴随标点模型（候选 FireRedPunc 或经许可核实的 sherpa-onnx 预置标点模型）；支持中英文混合、大小写、数字与常用符号规范化。验证：固定语料上标点测试通过；缺少伴随标点模型时界面明确提示且不静默提交未处理结果（或按 spec 定义的降级行为执行）；伴随标点模型许可证已记录。
- [ ] 4.4 接入语言与方言配置：模型清单声明支持范围，设置界面展示当前模型语言与方言能力，不支持时提示下载或切换模型。验证：核心与界面测试覆盖自动、中文、英文、粤语、日语、韩语及不支持组合；默认模型只使用已安装模型。
- [ ] 4.5 选定候选模型与默认模型组合，记录准确率、速度、体积与许可证对比，确保英文识别质量达到 benchmark 规范中定义的门槛。验证：`voice-cli` 或设备基准输出 JSON 报告；默认模型通过质量回归门槛；模型清单许可证字段完整。候选至少包含 SenseVoiceSmall INT8（MIT，默认）、Qwen3-ASR-0.6B INT8（Apache-2.0）与 Dolphin base（Apache-2.0）。
- [ ] 4.6 扩展方言候选：除普通话与粤语外，至少评估一种其他汉语方言或地区口音模型，按可用性、质量、体积与许可证决定是否纳入目录；优先评估 Qwen3-ASR-0.6B 或 Dolphin base 的方言能力。验证：技术调研记录候选模型实测结果；纳入目录的模型通过清单校验与基准；未纳入的候选记录原因。

## 5. 推理性能与加速

- [ ] 5.1 建立后端接口与能力探测，支持 CPU 必选路径、加速能力查询、初始化失败与推理失败回退 CPU。验证：模拟失败后端测试确认回退且不崩溃；基准报告记录实际后端。
- [ ] 5.2 评估并接入至少一个 GPU 或 NPU 加速后端：先检查 测试机 B 的 `libQnnHtp.so`、`libQnnSystem.so` 与 SoC 属性，再验证 sherpa-onnx QNN 的模型转换、运行时库打包、`ADSP_LIBRARY_PATH` 与设备端识别；无可用后端或模型时记录证据并保留 CPU。验证：设备端基准对比 CPU 与 QNN；加速不可用或结果不一致时自动回退 CPU 且记录原因。
- [ ] 5.3 优化识别时延与内存：模型预热、会话复用、音频缓冲减少复制、按内存压力释放资源，并设置峰值内存与温升检查。验证：测试机 B 上连续 20 次识别无崩溃与明显内存增长；峰值内存、首字延迟、整体延迟与实时率记录在基准报告中。

## 6. Android 输入法集成与会话隔离

- [ ] 6.1 将 `VoiceInputMethodService` 与录音流程切换到 Rust 核心，保留旧引擎构建开关用于对比与回退。验证：`./gradlew --no-daemon test lintDebug assembleDebug` 通过；新引擎与旧引擎均可在测试构建中启动。
- [ ] 6.2 实现会话隔离：输入会话变化、输入框失焦、键盘切换、应用切换、旋转、服务销毁与取消时，旧会话结果全部丢弃。验证：仪器测试或手工矩阵覆盖每种场景；旧结果不写入新输入框；取消后 1 秒内停止提交。
- [ ] 6.3 实现模型缺失、模型下载中、存储不足、麦克风权限拒绝与推理失败的用户提示，保证不崩溃且不提交空结果。验证：逐场景设备手工测试；界面文案与隐私说明一致；日志不包含 PCM 或完整转写文本。
- [ ] 6.4 更新架构文档、手动测试矩阵与设置界面说明，确保线程模型、权限、网络使用和模型管理流程与实现一致。验证：`docs/architecture.md` 与 `docs/manual-test.md` 评审通过；`rg "INTERNET|network"` 检查权限与隐私文档一致。

## 7. 基准、回归与发布

- [ ] 7.1 用现有 APK 在 测试机 B 上采集初始测量：版本、模型、语料版本、CER/WER、标点指标、首字延迟、整体延迟、实时率、峰值内存与温升，写入内部基准报告。验证：基准报告包含设备、系统、模型与后端信息；原始 JSON 可复现；至少覆盖中文、英文与一种方言样例。
- [ ] 7.2 编写可重复执行的基准脚本与回归检查，比较初始测量或上一稳定版本，失败时输出差异表。验证：脚本在桌面与设备路径至少各执行一次；人为注入性能回退时脚本返回非零并列出超阈值指标。
- [ ] 7.3 执行发布前检查：全量单元测试、Android lint、debug 与 release 构建、许可证与第三方声明、隐私说明、模型目录校验、发布标签与 CHANGELOG。验证：`./gradlew --no-daemon test lintDebug assembleDebug`、`cargo test --workspace`、`cargo clippy --workspace --all-targets -- -D warnings` 通过；发布检查表逐项勾选；APK 不含模型权重。
- [ ] 7.4 在真机完成最终验收矩阵并归档 OpenSpec 变更，记录遗留问题与后续模型族扩展计划。验证：测试机 B 验收记录包含安装、首次模型下载、本地导入、识别、标点、语言切换、取消与回退；执行 `openspec archive voice-input-platform` 成功。
