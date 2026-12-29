# Tasks

- [x] 1. 用户确认名称与仓库策略（2026-12-29）：第一轮定「声迹」，核查后发现 App Store 中国区有 5 个同名应用、GitHub 有同领域项目 ShengJi，用户改为选用非中文名；第二轮从 40 多个英文候选里选定 **Voxstroke**（App Store 美区/中国区与 GitHub 零同名）。仓库 public；旧仓库 `sterraMind/fcitx5-voice` 并行保留不归档；许可维持 Apache-2.0（上游归属保留，新代码可加用户自己的版权声明）。Logo 用户选定 `mic-lines`（麦克风轮廓，下方声波渐变为三行文字线）。包名与 applicationId 用户选定 `io.github.sterramind.voxstroke`（GitHub 页面域名倒写，不需要另购域名）。核查记录见内部文档 `docs/internal/research/product-naming-2026-12-29.md`（不入库）。
- [x] 2. 创建新仓库（public），全量推送旧仓库所有分支与标签（含上游归属历史）；LICENSE/NOTICE/THIRD_PARTY_NOTICES 随仓库带过去；main 已同步至 a1998d4。仓库先以 `sterraMind/shengji-voice` 创建，改名 Voxstroke 后重命名为 `sterraMind/voxstroke`。
- [ ] 3. 新仓库品牌落地：应用显示名改「Voxstroke」、namespace 与 applicationId 改为 `io.github.sterramind.voxstroke`（Kotlin 源码目录同步移动，64 个已跟踪文件引用旧包名）、启动图标换成 `mic-lines`、README/隐私说明更新名称与归属。
- [ ] 4. 新仓库功能推进（按优先级）：hotwords-memory-vocab → post-commit-correction → punctuation-output-policy → voice-panel-settings-entry → instant-model-switch。
- [ ] 5. （可选）Rust 核心 sherpa-ffi crate：封装 sherpa-onnx C API（推理编排、VAD、音频前处理），双端基准回归（测试机 A + 测试机 B）。
- [ ] 6. 发布新版本并更新 README / 隐私说明中的名称与归属。