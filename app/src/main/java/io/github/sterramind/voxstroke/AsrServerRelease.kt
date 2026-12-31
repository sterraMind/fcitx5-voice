package io.github.sterramind.voxstroke

/**
 * 本地 ASR 服务停止时的引擎释放与本地内存归还（openspec phone-asr-http-server）。
 *
 * 归还规则与输入法路径的 RESIDENCY_RELEASE 一致：确实释放了引擎才归还一次本地内存，
 * 整条释放路径只调用一次 [NativeHeapRelease.release]，不按引擎个数重复调用；
 * 释放数量为 0 时不归还。[NativeHeapRelease.release] 加载失败时返回 0，不抛异常。
 */
internal object AsrServerRelease {

    /** 一次释放的结果：释放的引擎数量、归还方式与归还耗时（毫秒）。 */
    data class Result(
        val releasedEngines: Int,
        val purgeMode: Int,
        val purgeMs: Long,
    )

    /**
     * 释放 [cache] 中全部就绪引擎，并在确实释放了引擎时调用一次 [purge] 归还本地内存。
     * 缓存为空（释放数量为 0）时不调用 [purge]，返回 null。
     *
     * @param releaser 每个引擎的释放动作，对应 [SherpaAsrEngine.release]。
     */
    fun <V : Any> releaseAndPurge(
        cache: RecognizerCache<V>,
        releaser: (V) -> Unit,
        purge: () -> Int,
    ): Result? {
        val released = cache.readyModelIds().size
        if (released <= 0) return null
        cache.release(releaser = releaser)
        val startedAtNanos = System.nanoTime()
        val purgeMode = purge()
        return Result(
            releasedEngines = released,
            purgeMode = purgeMode,
            purgeMs = (System.nanoTime() - startedAtNanos) / 1_000_000,
        )
    }
}