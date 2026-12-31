package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Test

class PrewarmPolicyTest {

    private class FakeEngine(val id: String)

    private fun entry(
        state: RecognizerCache.State,
        value: FakeEngine?,
        meta: Any? = null,
    ): RecognizerCache.Entry<FakeEngine> = RecognizerCache.Entry("model-a", state, value, 0L, meta = meta)

    @Test
    fun readyEntryWithMatchingSettingsSkipsWarm() {
        val settings = Any()
        val engine = FakeEngine("a")
        val decision = decidePrewarm(
            entry(RecognizerCache.State.READY, engine, settings),
            settingsMeta = settings,
            activeValue = engine,
        )
        assertEquals(PrewarmDecision.Skip("ready"), decision)
    }

    @Test
    fun readyEntryWithChangedSettingsBuildsWhenIdle() {
        val decision = decidePrewarm(
            entry(RecognizerCache.State.READY, FakeEngine("a"), meta = Any()),
            settingsMeta = Any(),
            activeValue = null,
        )
        assertEquals(PrewarmDecision.Build, decision)
    }

    @Test
    fun readyEntryHeldByActiveEngineSkipsWarm() {
        // 活跃引擎仍被识别会话使用：即使 meta 已过期也跳过预热，避免 onEvict 释放正在使用的实例。
        val engine = FakeEngine("a")
        val decision = decidePrewarm(
            entry(RecognizerCache.State.READY, engine, meta = Any()),
            settingsMeta = Any(),
            activeValue = engine,
        )
        assertEquals(PrewarmDecision.Skip("active_engine"), decision)
    }

    @Test
    fun loadingEntryBuilds() {
        val decision = decidePrewarm(
            entry(RecognizerCache.State.LOADING, null),
            settingsMeta = Any(),
            activeValue = null,
        )
        assertEquals(PrewarmDecision.Build, decision)
    }

    @Test
    fun missingEntryBuilds() {
        val decision = decidePrewarm(
            entry(RecognizerCache.State.MISSING, null),
            settingsMeta = Any(),
            activeValue = null,
        )
        assertEquals(PrewarmDecision.Build, decision)
    }

    @Test
    fun readyValueNotHeldByActiveEngineRebuilds() {
        val decision = decidePrewarm(
            entry(RecognizerCache.State.READY, FakeEngine("a"), meta = Any()),
            settingsMeta = Any(),
            activeValue = FakeEngine("b"),
        )
        assertEquals(PrewarmDecision.Build, decision)
    }
}
