# AGENTS.md

本文件是项目级开发约定，与用户全局规则同时生效；冲突时以用户当前指令为准。

## 项目定位

- 初始目标：交付 Android 开源离线语音输入法，适合与 AI Agent 对话，支持自动识别、自动标点、多语言与方言配置，模型由用户按需下载。
- 最终目标：以共享的 Rust 推理核心构建多端语音输入生态，Android 为第一端，后续扩展桌面端与其他端。
- 上游来源：`stormrise/fcitx5-sensevoice`，Apache-2.0。保留 `LICENSE`、`NOTICE`、`THIRD_PARTY_NOTICES.md`；修改上游文件时在文件头或提交说明中标注。
- APK 不内置模型；模型通过模型管理器下载或由用户本地导入。

## 架构边界

- Kotlin 负责 Android 界面、输入法服务、输入会话、权限与生命周期；Rust 负责音频前处理、VAD、推理编排、解码、模型校验与运行时抽象。跨语言接口在 design.md 中确定后保持稳定。
- 主线程不读取 PCM，不执行推理；推理任务必须支持取消；识别结果提交前校验输入会话与录音代次，防止串写到新的输入框。
- 模型文件放在应用私有目录或用户选择的目录，路径从配置读取，禁止硬编码路径与生产数据 mock。
- 默认离线；除用户主动下载或更新模型外不发起网络请求；音频不落盘；日志不包含原始音频与完整转写文本。

## OpenSpec 工作流

- 行为变化先走 OpenSpec：`proposal` → `specs` → `design` → `tasks` → `apply` → `archive`。
- OpenSpec 产物使用中文；结构标题与 `SHALL`/`MUST` 保留英文；spec 描述可观察行为与验收场景，不写内部类名和实现步骤。
- 一个变更只解决一个内聚目标；完成后归档，不长期保留多个并行变更。
- 内部调研文档写入 `docs/internal/` 且不提交 Git；公开文档写入 `docs/` 并随版本维护。

## Issue 处理规范

- 收到外部 Issue 按 `docs/issue-triage-sop.md` 处理：先按代码、测试、配置与清单核对报告事实，再分流为文档修正、代码修复、功能评估或补充信息四类，逐条给出结论。
- 报告人提出的建议不要求全部实现；不采纳时必须在答复中写明理由和可用的替代办法。
- 文档修正必须覆盖全部副本（双语 README、`PRIVACY.md`、应用内 `privacy_policy.txt`、`docs/architecture.md`、`docs/google-play-listing.md`），并用单元测试防止旧表述回归。

## 分支、提交与版本

- 一个功能点创建一个分支，从 `main` 拉出；分支命名使用 `feat/<scope>-<short>`、`fix/<scope>-<short>`、`docs/<scope>-<short>`、`chore/<scope>-<short>`。
- 提交保持原子化，提交信息使用 Conventional Commits：`feat`、`fix`、`docs`、`refactor`、`test`、`chore`、`build`、`ci`，并写明范围与简述。
- 合并前先同步 `main` 并运行相关验证；合并后删除功能分支。禁止直接向 `main` 提交未经验证的改动。
- 版本号使用语义化版本，预发布阶段为 `0.x.y`；`versionCode` 单调递增；每次发布更新 `CHANGELOG.md`、打标签 `vX.Y.Z`，并执行发布检查表。
- 禁止提交构建产物、`.tmp-run/`、`docs/internal/`、密钥与模型权重。

## 验证与质量

- 功能分支只运行与改动相关的检查；合并前在集成状态运行 `./gradlew --no-daemon test lintDebug assembleDebug`；涉及 Rust 时运行对应的 `cargo test` 与 `cargo clippy`。
- 模型、推理与输入法改动必须附 测试机 B 基准对比：字错误率或词错误率、标点指标、首字延迟、实时率、峰值内存与温升，并记录命令与日志路径。
- 输入法改动必须验证：输入会话切换、取消、失焦、旋转、进程重建、无网络、下载中断、存储不足与损坏模型。
- 每个缺陷先复现再修复；失败时先查日志并检索资料，不盲目绕过。

## 模型与许可

- 模型清单记录标识、版本、语言与方言、体积、速度与质量标签、SHA-256、许可证与来源地址。
- 下载前展示模型许可与体积；哈希校验失败不得加载；删除模型时清理缓存与索引。
- 许可不明的权重不得进入默认目录；不得绕过许可确认。

## 工具与工作区

- 代码检索优先使用 `rg` 与 `sg`；代码索引使用 gitnexus，OpenViking 与 serena 在服务可用时使用。
- 隔离改动使用 git worktree；高风险实验使用 layerfs 分支与检查点。
- 临时文件只写入 `.tmp-run/<会话标识>/` 或 `$TEMP`，不提交 Git。
