package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommittedSegmentTrackerTest {

    @Test
    fun tracksLastCommittedSegment() {
        val tracker = CommittedSegmentTracker()
        assertFalse(tracker.hasSegment())
        assertNull(tracker.lastSegment())

        tracker.record("你好，世界。")
        assertTrue(tracker.hasSegment())
        assertEquals("你好，世界。", tracker.lastSegment())
        assertEquals(6, tracker.lastSegmentLength())
    }

    @Test
    fun emptySegmentIsTreatedAsNone() {
        val tracker = CommittedSegmentTracker()
        tracker.record("abc")
        tracker.record("")
        assertFalse(tracker.hasSegment())
        assertNull(tracker.lastSegment())
    }

    @Test
    fun resetClearsLastSegment() {
        val tracker = CommittedSegmentTracker()
        tracker.record("abc")
        tracker.reset()
        assertFalse(tracker.hasSegment())
        assertEquals(0, tracker.lastSegmentLength())
    }
}
