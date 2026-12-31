package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognizerCacheTest {

    private class FakeEngine(val id: String) {
        var released = false
    }

    @Test
    fun getCreatesLoadingThenMarkReady() {
        val cache = RecognizerCache<FakeEngine>(capacity = 2, loader = { FakeEngine(it) })
        val entry = cache.get("a")
        assertEquals(RecognizerCache.State.LOADING, entry.state)

        val engine = FakeEngine("a")
        cache.markReady(entry, engine, 12_000_000L)
        assertEquals(RecognizerCache.State.READY, entry.state)
        assertEquals(engine, entry.value)
        assertEquals(12_000_000L, entry.loadElapsedNanos)
        assertEquals(listOf("a"), cache.readyModelIds())
    }

    @Test
    fun markMissingClearsValue() {
        val cache = RecognizerCache<FakeEngine>(capacity = 2, loader = { FakeEngine(it) })
        val entry = cache.get("a")
        cache.markMissing(entry, "boom")
        assertEquals(RecognizerCache.State.MISSING, entry.state)
        assertEquals(null, entry.value)
        assertEquals("boom", entry.lastError)
        assertTrue(cache.readyModelIds().isEmpty())
    }

    @Test
    fun lruEvictsLeastRecentlyUsedAndReleasesIt() {
        val evicted = mutableListOf<String>()
        val cache = RecognizerCache<FakeEngine>(
            capacity = 2,
            loader = { FakeEngine(it) },
            onEvict = { evicted.add(it.id); it.released = true },
        )
        val a = cache.get("a")
        cache.markReady(a, FakeEngine("a"), 1)
        val b = cache.get("b")
        cache.markReady(b, FakeEngine("b"), 1)
        // touch "a" so "b" becomes least recently used
        cache.get("a")

        val c = cache.get("c")
        cache.markReady(c, FakeEngine("c"), 1)

        assertEquals(listOf("b"), evicted)
        assertEquals(listOf("a", "c"), cache.readyModelIds())
        assertFalse(cache.readyModelIds().contains("b"))
    }

    @Test
    fun releaseExceptKeepsCurrentModel() {
        val released = mutableListOf<String>()
        val cache = RecognizerCache<FakeEngine>(
            capacity = 2,
            loader = { FakeEngine(it) },
            onEvict = { released.add(it.id); it.released = true },
        )
        val a = cache.get("a")
        cache.markReady(a, FakeEngine("a"), 1)
        val b = cache.get("b")
        cache.markReady(b, FakeEngine("b"), 1)

        val releasedCount = cache.releaseExcept("a")

        assertEquals(1, releasedCount)
        assertEquals(listOf("b"), released)
        assertEquals(listOf("a"), cache.readyModelIds())
        assertNotNull(cache.get("a").value)
        assertEquals(0, cache.releaseExcept("a"))
    }

    @Test
    fun releaseClearsEverything() {
        val released = mutableListOf<String>()
        val cache = RecognizerCache<FakeEngine>(
            capacity = 2,
            loader = { FakeEngine(it) },
            onEvict = { released.add(it.id); it.released = true },
        )
        val a = cache.get("a")
        cache.markReady(a, FakeEngine("a"), 1)
        cache.release()
        assertEquals(listOf("a"), released)
        assertTrue(cache.readyModelIds().isEmpty())
    }
}
