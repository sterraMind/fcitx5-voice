# Proposal

## Why

语音面板目前只有返回、删除、回车、麦克风四个控件，用户调整识别设置必须退出语音输入、从系统设置或通知进入应用设置，路径长。用户要求在语音输入界面新增设置入口。

## What Changes

- `input_view.xml` 增加设置按钮（齿轮图标），点击打开本输入法的 `SettingsActivity`。
- 按钮位置与现有四角控件风格一致（48dp 触控区、16dp 边距），夜间模式配色跟随 `voice_surface` 主题。
- 不新增权限、不新增 Activity。

## Impact

- `input_view.xml`、`VoiceInputMethodService.kt`（绑定点击事件）、`strings.xml` 四语言、`colors.xml`（如需）。