package io.github.sterramind.voxstroke

/**
 * 预热前置判定：给定缓存条目、待预热的设置元数据与当前活跃引擎引用，决定是否需要后台构建。
 * 纯函数、不触碰 Android 类型，便于 JVM 单测覆盖跳过规则。
 */
internal sealed interface PrewarmDecision {
    /** 无需构建；[reason] 写入 WARM_SKIP 日志。 */
    data class Skip(val reason: String) : PrewarmDecision

    /** 缓存缺失、仍在加载或设置已变化：需要后台构建。 */
    object Build : PrewarmDecision
}

/**
 * 预热决策规则：
 * 1. 缓存项已 READY 且 meta 与设置一致 → 跳过（已就绪）。
 * 2. 缓存值仍被活跃引擎持有（即使设置已变）→ 跳过：重建会经 onEvict 释放该引擎，
 *    而它正是当前识别会话在用的实例；留待会话结束后的预热或下次装载再重建。
 * 3. 其余（缺失、加载中、设置已变且无人使用）→ 构建。
 */
internal fun <V : Any> decidePrewarm(
    entry: RecognizerCache.Entry<V>,
    settingsMeta: Any?,
    activeValue: Any?,
): PrewarmDecision =
    when {
        entry.state == RecognizerCache.State.READY && entry.value != null && entry.meta == settingsMeta ->
            PrewarmDecision.Skip("ready")

        entry.value != null && entry.value === activeValue ->
            PrewarmDecision.Skip("active_engine")

        else -> PrewarmDecision.Build
    }
