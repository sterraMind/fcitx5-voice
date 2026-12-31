package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeHeapReleaseTest {

    private fun releaseWith(
        load: () -> Unit = {},
        purge: () -> Int,
    ): Pair<Int, List<String>> {
        val logged = mutableListOf<String>()
        val release = NativeHeapRelease(
            load = load,
            purge = purge,
            log = { message, _ -> logged.add(message) },
        )
        return release.release() to logged
    }

    @Test
    fun returnsPurgeAllMode() {
        val (mode, logged) = releaseWith(purge = { 2 })
        assertEquals(2, mode)
        assertEquals(emptyList<String>(), logged)
    }

    @Test
    fun returnsPurgeMode() {
        val (mode, _) = releaseWith(purge = { 1 })
        assertEquals(1, mode)
    }

    @Test
    fun returnsNotExecutedMode() {
        val (mode, _) = releaseWith(purge = { 0 })
        assertEquals(0, mode)
    }

    @Test
    fun returnsZeroWhenLibraryIsMissing() {
        val (mode, logged) = releaseWith(
            load = { throw UnsatisfiedLinkError("no voxstrokeheap") },
            purge = { 2 },
        )
        assertEquals(0, mode)
        assertEquals(1, logged.size)
    }

    @Test
    fun returnsZeroWhenNativeCallThrows() {
        val (mode, logged) = releaseWith(
            purge = { throw UnsatisfiedLinkError("no nativePurge") },
        )
        assertEquals(0, mode)
        assertEquals(1, logged.size)
    }

    @Test
    fun returnsZeroForUnexpectedMode() {
        val (mode, _) = releaseWith(purge = { 7 })
        assertEquals(0, mode)
    }

    @Test
    fun loadsLibraryOnlyOnce() {
        var loadCount = 0
        var purgeCount = 0
        val release = NativeHeapRelease(
            load = { loadCount++ },
            purge = { purgeCount++; 1 },
            log = { _, _ -> },
        )

        assertEquals(1, release.release())
        assertEquals(1, release.release())

        assertEquals(1, loadCount)
        assertEquals(2, purgeCount)
    }
}
