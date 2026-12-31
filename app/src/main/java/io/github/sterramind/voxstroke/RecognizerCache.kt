package io.github.sterramind.voxstroke

/**
 * 模型识别器缓存（recognizer cache）：让「切换识别模型 / 再次开始语音输入」不必每次重新加载 ONNX 权重。
 *
 * 设计约束（对齐 OpenSpec change `instant-model-switch`）：
 *  - 泛型 [V] 缓存「已初始化」的引擎/识别器实例，避免重复加载；
 *  - LRU，上限 [capacity]（默认 2）个实例；超出时淘汰最久未用的；
 *  - 三态：[State.READY] 可直接用、[State.LOADING] 正在后台加载、[State.MISSING] 加载失败/文件缺失；
 *  - 用 [System.nanoTime] 度量加载耗时，供预热与耗时上报；
 *  - 加载失败（如 OOM / 文件缺失）时回退为 [State.MISSING]，调用方需能安全降级为「现加载」；
 *  - 调用方（[VoiceInputMethodService]）在 onTrimMemory / onDestroy 时调用 [release] 主动归还内存。
 */
internal class RecognizerCache<V : Any>(
    private val capacity: Int = 2,
    private val loader: (String) -> V,
    /** 淘汰/清空缓存项时释放底层资源（如 ONNX 会话）；为空则由调用方自行处理。 */
    private val onEvict: ((V) -> Unit)? = null,
) {

    enum class State { READY, LOADING, MISSING }

    class Entry<V : Any>(
        val modelId: String,
        var state: State,
        var value: V?,
        var lastAccessNanos: Long,
        var loadElapsedNanos: Long = 0L,
        var lastError: String? = null,
        /** 与缓存值一起记录的上下文快照（例如构建该值时的 AsrSettings），供复用前比对。 */
        var meta: Any? = null,
    )

    private val entries = LinkedHashMap<String, Entry<V>>()

    /**
     * 取（必要时创建）[modelId] 的缓存项。
     * 若该模型已就绪则直接返回 READY 项；否则返回 LOADING 项，由调用方负责在后台执行 [loader]
     * 并通过 [markReady] / [markMissing] 落状态。
     */
    @Synchronized
    fun get(modelId: String): Entry<V> {
        val existing = entries[modelId]
        if (existing != null) {
            touch(existing)
            return existing
        }
        val fresh = Entry<V>(modelId, State.LOADING, null, System.nanoTime())
        entries[modelId] = fresh
        evictIfNeeded()
        return fresh
    }

    /** 后台加载成功：写入值并置 READY，同时记录加载耗时。若覆盖了旧值，先释放旧值。 */
    @Synchronized
    fun markReady(entry: Entry<V>, value: V, loadElapsedNanos: Long) {
        val previous = entry.value
        entry.value = value
        entry.state = State.READY
        entry.loadElapsedNanos = loadElapsedNanos
        entry.lastError = null
        touch(entry)
        if (previous != null && previous !== value) onEvict?.invoke(previous)
    }

    /** 加载失败（OOM / 文件缺失等）：置 MISSING，调用方应回退为「现加载」。 */
    @Synchronized
    fun markMissing(entry: Entry<V>, error: String? = null) {
        entry.state = State.MISSING
        entry.value = null
        entry.lastError = error
    }

    /** 从 LRU 中移除某模型（卸载模型时调用），并释放其缓存值。 */
    @Synchronized
    fun evict(modelId: String, releaser: ((V) -> Unit)? = onEvict) {
        val e = entries.remove(modelId)
        e?.value?.let { (releaser ?: onEvict)?.invoke(it) }
    }

    /** 主动归还全部缓存（onDestroy 调用）。 */
    @Synchronized
    fun release(releaser: ((V) -> Unit)? = onEvict) {
        entries.values.forEach { e -> e.value?.let { (releaser ?: onEvict)?.invoke(it) } }
        entries.clear()
    }

    /** 归还除 [keepModelId] 外的缓存（onTrimMemory 调用），保留当前正在使用的引擎；返回归还的引擎数量。 */
    @Synchronized
    fun releaseExcept(keepModelId: String, releaser: ((V) -> Unit)? = onEvict): Int {
        val toRemove = entries.keys.filter { it != keepModelId }
        toRemove.forEach { id ->
            val e = entries.remove(id)
            e?.value?.let { (releaser ?: onEvict)?.invoke(it) }
        }
        return toRemove.size
    }

    /** 当前缓存内已就绪的模型 id，用于预热判断。 */
    @Synchronized
    fun readyModelIds(): List<String> =
        entries.values.filter { it.state == State.READY }.map { it.modelId }

    private fun touch(entry: Entry<V>) {
        entry.lastAccessNanos = System.nanoTime()
        entries.remove(entry.modelId)
        entries[entry.modelId] = entry
    }

    private fun evictIfNeeded() {
        while (entries.size > capacity) {
            val lruKey = entries.entries.firstOrNull()?.key ?: break
            val removed = entries.remove(lruKey)
            removed?.value?.let { onEvict?.invoke(it) }
        }
    }
}
