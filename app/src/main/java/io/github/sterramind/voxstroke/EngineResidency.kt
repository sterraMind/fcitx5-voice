package io.github.sterramind.voxstroke

/**
 * 进程级模型驻留协调器（openspec model-residency-setting，design.md 决策 2/3/4/5）。
 *
 * - 维护活跃 owner 集合：所有 owner 都释放后才进入空闲排程。
 * - 空闲到期后若识别仍忙（isBusy），按 busyRetryDelayMillis 重试而不是直接释放。
 * - 纯 JVM 实现：调度器、档位来源、忙碌判定、时钟全部注入，单元测试不依赖 Android。
 */
internal interface ResidencyScheduler {
    fun postDelayed(delayMillis: Long, action: Runnable)
    fun removeCallbacks(action: Runnable)
}

internal class EngineResidency(
    private val scheduler: ResidencyScheduler,
    private val loadResidency: () -> ModelResidency,
    private val isBusy: () -> Boolean,
    private val releaseEngines: () -> Unit,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val busyRetryDelayMillis: Long = DEFAULT_BUSY_RETRY_MILLIS,
) {
    private val activeOwners = mutableSetOf<String>()
    private var pendingRelease: Runnable? = null

    /** 本次空闲排程的挂钟时间戳；未排程时为 -1。测试与诊断用。 */
    var armedAtMillis: Long = -1L
        private set

    fun activeOwnerCount(): Int = activeOwners.size

    /** 指定 owner 是否仍持有模型；本地 ASR 服务停止时据此判断能否释放输入法正在用的引擎。 */
    fun holdsOwner(owner: String): Boolean = synchronized(activeOwners) { owner in activeOwners }

    fun acquire(owner: String) {
        activeOwners += owner
        cancelPendingRelease()
    }

    fun release(owner: String) {
        activeOwners -= owner
        if (activeOwners.isEmpty()) {
            scheduleIdleRelease()
        }
    }

    /** 按当前档位重新排程；owner 非空或档位为常驻时不排程。设置变更后由调用方触发。 */
    fun scheduleIdleRelease() {
        cancelPendingRelease()
        if (activeOwners.isNotEmpty()) return
        val residency = loadResidency()
        if (residency == ModelResidency.RESIDENT) return
        val task = Runnable { onIdleDeadline() }
        pendingRelease = task
        armedAtMillis = nowMillis()
        scheduler.postDelayed(residency.idleMillis ?: 0L, task)
    }

    fun cancelIdleRelease() {
        cancelPendingRelease()
    }

    private fun onIdleDeadline() {
        pendingRelease = null
        if (activeOwners.isNotEmpty()) return
        if (loadResidency() == ModelResidency.RESIDENT) return
        if (isBusy()) {
            // 识别进行中：不释放，稍后重查；识别结束也会经 release/scheduleIdleRelease 再触发。
            val retry = Runnable { onIdleDeadline() }
            pendingRelease = retry
            scheduler.postDelayed(busyRetryDelayMillis, retry)
            return
        }
        releaseEngines()
    }

    private fun cancelPendingRelease() {
        pendingRelease?.let { scheduler.removeCallbacks(it) }
        pendingRelease = null
        armedAtMillis = -1L
    }

    companion object {
        const val DEFAULT_BUSY_RETRY_MILLIS = 1_000L

        @Volatile
        private var instance: EngineResidency? = null

        /** 进程级单例；首次由输入法服务安装真实依赖。 */
        fun shared(factory: () -> EngineResidency): EngineResidency =
            instance ?: synchronized(this) {
                instance ?: factory().also { instance = it }
            }

        /** 丢弃单例，供服务销毁后重建时重新安装依赖。 */
        fun reset() {
            instance = null
        }
    }
}