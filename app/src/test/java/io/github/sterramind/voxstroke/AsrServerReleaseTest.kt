package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AsrServerReleaseTest {

    private fun cacheWith(readyIds: List<String>): RecognizerCache<String> {
        val cache = RecognizerCache<String>(capacity = 2, loader = { it })
        readyIds.forEach { cache.markReady(cache.get(it), it, 0L) }
        return cache
    }

    @Test
    fun purgesOnceWhenEnginesReleased() {
        val cache = cacheWith(listOf("model-a"))
        val released = mutableListOf<String>()
        var purgeCalls = 0
        val result = AsrServerRelease.releaseAndPurge(
            cache = cache,
            releaser = { released.add(it) },
            purge = { purgeCalls += 1; 2 },
        )
        assertEquals(1, purgeCalls)
        assertEquals(listOf("model-a"), released)
        assertEquals(1, result?.releasedEngines)
        assertEquals(2, result?.purgeMode)
    }

    @Test
    fun purgesOncePerPathNotPerEngine() {
        val cache = cacheWith(listOf("model-a", "model-b"))
        val released = mutableListOf<String>()
        var purgeCalls = 0
        val result = AsrServerRelease.releaseAndPurge(
            cache = cache,
            releaser = { released.add(it) },
            purge = { purgeCalls += 1; 1 },
        )
        assertEquals(2, released.size)
        assertEquals(1, purgeCalls)
        assertEquals(2, result?.releasedEngines)
    }

    @Test
    fun skipsPurgeWhenNothingReleased() {
        val cache = cacheWith(emptyList())
        var purgeCalls = 0
        val result = AsrServerRelease.releaseAndPurge(
            cache = cache,
            releaser = { error("releaser must not run on an empty cache") },
            purge = { purgeCalls += 1; 2 },
        )
        assertNull(result)
        assertEquals(0, purgeCalls)
    }
}