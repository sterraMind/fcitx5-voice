# Tasks

- [x] 1. `AppSettings` 新增 `KEY_ASR_SERVER_BIND_MODE`（auto/all/custom）与 `KEY_ASR_SERVER_BIND_HOST`，`AsrServerSettings` 增加 `bindMode`/`bindHost` 字段，读写与默认值（auto）同步。验证：编译通过。
- [x] 2. `AsrServerBind` 改为 `resolve(settings, interfaces)` 纯函数并新增 `AsrServerInterface`/`AsrServerBindResult`/`AsrServerBindError`；服务启动时枚举一次接口并复用解析结果，解析失败时不监听并停止服务。验证：编译通过。
- [x] 3. 设置页新增「监听地址」下拉与「指定地址」输入框：选项三档、custom 模式显示输入框、非法 IPv4 保存时提示且回退到已保存值、监听设置变化且解析通过时重启运行中的服务。验证：编译通过 + 单元测试。
- [x] 4. 设置页新增「本机地址」列表：`onResume` 重新枚举接口，按「接口名 地址」逐行展示，点击填入输入框并切到「指定地址」。验证：编译通过。
- [x] 5. 单元测试 `AsrServerBindTest`：auto 有/无 tailscale0（含仅回环地址）、all 绑定 `0.0.0.0`、custom 合法/非法格式/不在接口/空白、IPv4 校验边界（前导零、256、段数）。验证：`:app:testDebugUnitTest`。
- [x] 6. 四语言 strings 同步（10 个新键：模式三档、地址提示、本机地址、空列表、非法提示、三种失败原因）。验证：`LocaleResourcesTest`。
- [x] 7. 运行 `openspec validate asr-server-bind-address --strict`、`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。
- [ ] 8. 真机验证（待测试机空闲后由主会话执行）：切换三种模式分别确认通知与设置页显示的地址与实际绑定一致；指定一个不在本机接口上的地址确认服务不启动且设置页显示原因；点击「本机地址」列表确认填入与切换模式生效；默认（自动）行为与变更前一致。
