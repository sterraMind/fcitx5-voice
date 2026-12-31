# Tasks

- [x] 1. 实现 `RecognizerCache`（LRU 上限 2、ready/loading/missing 三态、nanoTime 度量）。验证：单测覆盖状态机。
- [x] 2. `VoiceInputMethodService` 接入缓存：会话开始 acquire、会话结束保留、`onTrimMemory`/`onDestroy` 清理。验证：手动 + 日志。
- [x] 3. 预热时机：进程启动、设置切换模型、会话结束后异步预热。验证：日志时序。
- [x] 4. 内存不足捕获与提示；释放缓存回退。验证：代码审查（本轮不做真机内存压力实测，按用户要求）。
- [ ] 5. 真机度量：测试机 A 与 测试机 B 各 10 次切换，记录 P95 ≤ 100ms；数据入 `docs/internal/`。（2026-12-31 测试机 A 小米 10S 已完成：10 次交替切换全部命中缓存，reuseMs 的 P95 为 0 毫秒，记录见 `docs/internal/research/instant-model-switch-mi10s-measurement.md`；测试机 B 一加 13 按用户要求暂缓。）
- [ ] 6. 测试机 A 验证通过后 测试机 B 仅安装验证。
- [x] 7. `gradlew --no-daemon test lintDebug assembleDebug` 通过。
