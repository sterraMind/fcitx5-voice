# Google Play listing

Use this document when filling in Google Play Console. Assets are generated under `docs/play-store/`.

## Closed testing (Alpha)

1. Join the tester Google Group: **stormrisebeta@googlegroups.com**
2. Open the Closed testing link and install from Google Play

[![Get it on Google Play](play-store/google-play-badge-en.png)](https://play.google.com/apps/testing/io.github.sterramind.voxstroke)

中文版徽章：[![在 Google Play 上加入测试](play-store/google-play-badge-zh-cn.png)](https://play.google.com/apps/testing/io.github.sterramind.voxstroke)

| Field | Value |
|---|---|
| Track | Closed testing → Alpha |
| Version | `0.2.0` (version code `9`) |
| Tester Google Group | stormrisebeta@googlegroups.com |
| Join on the web | https://play.google.com/apps/testing/io.github.sterramind.voxstroke |
| Join on Android | https://play.google.com/store/apps/details?id=io.github.sterramind.voxstroke |

Testers must join the Google Group before the Play links work on device.

## App access

| Field | Value |
|---|---|
| Package name | `io.github.sterramind.voxstroke` |
| Version name | `0.2.0` |
| Version code | `9` |
| Default language | Chinese (Simplified) |
| Category | Tools or Productivity |
| Contact | Configure in Play Console (not stored in this repository) |
| Website | https://github.com/sterraMind/voxstroke |
| Privacy policy URL | https://github.com/sterraMind/voxstroke/blob/main/PRIVACY.md |

## Short description (80 chars)

```text
纯离线语音输入法，支持本地模型导入、自动标点和自动纠错，无需联网。
```

## Full description

```text
Voxstroke 是一款纯离线的 Android 语音输入法。

通过 sherpa-onnx、Silero VAD 和本地 ASR 模型，在设备本地完成语音识别，无需网络连接，不上传录音，不包含广告或遥测。

主要特性：
• 本地识别：录音与识别全程在设备本地完成；仅在用户主动前往模型市场下载模型、或开启「云端大模型润色」并把识别文本发往自己配置的接口时联网，不上传音频
• 模型导入：在设置页导入本地 ZIP 模型包并切换识别模型
• 自动标点与自动纠错：内置标点模型，支持自定义替换规则
• 多语言识别：支持普通话、粤语、英语、日语、韩语及自动识别
• 与 Fcitx5 配合：Fcitx5 可通过语音输入按钮切换到此输入法
• 可配置：识别语言、智能格式化（ITN）、收音灵敏度、停顿结束时长
• 分段输入：检测到语音停顿后自动识别并插入文字

使用方法：
1. 在系统设置中启用并授予麦克风权限
2. 在 Fcitx5 中开启「显示语音输入按钮」
3. 在输入框中点击 Fcitx5 的语音按钮即可使用

重要说明：
本项目为非官方项目，与 Fcitx、SenseVoice、FunASR、Google、Android 及其所有者无隶属或关联关系。产品名称与商标属于各自所有者。

已知限制：
• 仅支持 arm64-v8a 设备
• 应用体积较大（内置离线模型）
• 按语音停顿分段提交，非逐字流式显示
```

## Release notes (v0.2.0)

```text
• 支持导入本地 ZIP 模型包并在设置页切换识别模型
• 新增自动标点与可配置自动纠错规则
• 识别引擎支持 SenseVoice、Paraformer、Whisper、FunASR Nano、Qwen3-ASR 模型族
• 界面语言改用系统级应用语言设置，Android 12 及以下重启后也能保持
• 修复深色模式下设置页按钮文字看不清
• 设置页、说明页滚动时不再压到状态栏和导航栏
• 不支持的系统语言回退为英文
```

## Release notes (v0.1.5)

```text
• 启动器名称改回 Fcitx5 Voice
• 修复设置页手动切换界面语言
```

## Release notes (v0.1.4)

```text
• 修复设置页手动切换界面语言
• 模型改为 Play Asset Delivery 分包，后续代码更新不必重下模型
```

## Release notes (v0.1.3)

```text
• 界面支持中文、英语、日语、韩语
• 设置页可手动切换界面语言
```

## Release notes (v0.1.2)

```text
• 设置页优化：输入法/麦克风启用引导、卡片式界面
• 全面屏与挖孔屏适配
• 文档补充 Alpha 测试邮件组加入说明
```

## Release notes (v0.1.1)

```text
• 提升到 Closed testing (Alpha)
• 纯离线 SenseVoice 中文语音输入法
• 支持普通话、粤语、英语、日语、韩语
• 可配置收音灵敏度与停顿结束时长
• 与 Fcitx5 Android 语音输入按钮配合使用
```

## Release notes (v0.1.0)

```text
• 首次公开发布
• 纯离线 SenseVoice 中文语音输入法
```

## Graphics

| Asset | Path |
|---|---|
| Hi-res icon (512x512) | `docs/play-store/icon-512.png` |
| Feature graphic (1024x500) | `docs/play-store/feature-graphic.png` |
| Phone screenshots | `docs/play-store/phone/*.png` |
| Google Play badge (zh-CN) | `docs/play-store/google-play-badge-zh-cn.png` |
| Google Play badge (en) | `docs/play-store/google-play-badge-en.png` |

Regenerate with:

```bash
python3 scripts/generate-play-store-assets.py
```

## Data safety

| Question | Answer |
|---|---|
| Collect or share user data? | No |
| Encrypted in transit | Not applicable |
| Request data deletion | Not applicable |
| Microphone | Used for voice input; processed on device by default; not stored. Audio is uploaded only if the user enables the remote speech service, and then only to the endpoint the user configured |
| Analytics / ads / accounts | No |
| Remote speech service (off by default) | When on (after an upload warning is confirmed), captured audio is sent as WAV to the transcription endpoint the user configured and the returned text is inserted as-is; it does not pass through the project operator |
| Cloud LLM refinement (off by default) | When on, recognized text goes to the endpoint the user configured; it does not pass through the project operator |

## Content rating

Expected result: Everyone / 全年龄.

## Device targeting

- Phones: yes
- Tablets: not specifically optimized
- ABIs: `arm64-v8a` only
- Min SDK: 28 (Android 9)
- Target SDK: 36

## Upload artifact

Build a signed Android App Bundle:

```bash
./scripts/create-upload-keystore.sh
./scripts/package-release.sh
```

Upload:

```text
app/build/outputs/bundle/release/app-release.aab
```

Checksum:

```text
app/build/outputs/bundle/release/SHA256SUMS
```

## Pre-upload checklist

- [ ] Replace the upload keystore passwords if you used the script defaults
- [ ] Back up `upload-keystore.jks` and `keystore.properties`
- [ ] Complete the manual matrix in `docs/manual-test.md`
- [x] Confirm Play App Signing enrollment during first upload
- [x] Upload `app-release.aab` to Closed testing (Alpha)
