package io.github.sterramind.voxstroke

import android.content.Context
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 进程级识别引擎宿主（openspec phone-asr-http-server，design.md 决策 4）。
 *
 * 输入法服务与本地 ASR 服务在同一进程内共享同一份 [RecognizerCache]：
 * - 两侧通过同一个 [EngineResidency] 协调模型驻留，owner 分别是 [OWNER_IME] 与 [OWNER_SERVER]；
 * - 空闲释放时通过 [addReleaseListener] 通知各使用方清掉自己持有的引擎引用；
 * - [isBusy] 同时看输入法与服务的占用，任一侧忙时不释放引擎。
 *
 * 引擎实例仍然由各自的使用方构造与释放，这里只负责共享缓存与释放协调。
 */
internal object AsrEngineHost {
    const val OWNER_IME = "ime"
    const val OWNER_SERVER = "server"

    /** 已初始化引擎的 LRU 缓存（上限 2 个），淘汰时回调 [SherpaAsrEngine.release] 归还内存。 */
    val cache: RecognizerCache<SherpaAsrEngine> = RecognizerCache(
        capacity = 2,
        loader = { error("engines are built explicitly by their owner") },
        onEvict = { it.release() },
    )

    /** 输入法忙碌判定；输入法服务存活期间由它安装，销毁时置空。 */
    @Volatile
    var imeBusyProvider: (() -> Boolean)? = null

    /** 本地 ASR 服务是否有识别任务在跑。 */
    @Volatile
    var serverBusy: Boolean = false

    private val releaseListeners = CopyOnWriteArrayList<() -> Unit>()

    fun isBusy(): Boolean = (imeBusyProvider?.invoke() ?: false) || serverBusy

    fun addReleaseListener(listener: () -> Unit) {
        releaseListeners += listener
    }

    fun removeReleaseListener(listener: () -> Unit) {
        releaseListeners -= listener
    }

    /** 释放缓存中的全部引擎并通知使用方清理引用；由 [EngineResidency] 的空闲排程调用。 */
    fun releaseAll() {
        cache.release()
        releaseListeners.forEach { it() }
    }

    /**
     * 安装（或复用）进程级驻留协调器。先安装的一方提供调度器与忙碌判定，
     * 后启动的一方拿到同一个实例，从而共享 owner 集合与空闲排程。
     */
    fun residency(context: Context, scheduler: ResidencyScheduler): EngineResidency =
        EngineResidency.shared {
            val appContext = context.applicationContext ?: context
            EngineResidency(
                scheduler = scheduler,
                loadResidency = { AppSettings(appContext).loadModelResidency() },
                isBusy = ::isBusy,
                releaseEngines = ::releaseAll,
            )
        }
}
