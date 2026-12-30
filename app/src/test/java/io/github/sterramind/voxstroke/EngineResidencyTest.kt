package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 空闲释放协调器的排程/取消/忙碌保护/档位切换/owner 集合语义（openspec model-residency-setting 第 2 项单测）。 */
class EngineResidencyTest {

    /** 可控时钟的调度器：advanceBy 按到期顺序执行任务。 */
    private class FakeScheduler : ResidencyScheduler {
        private class Task(val dueAt: Long, val action: Runnable)

        val pending = mutableListOf<Task>()
        var now = 0L

        override fun postDelayed(delayMillis: Long, action: Runnable) {
            pending.add(Task(now + delayMillis, action))
        }

        override fun removeCallbacks(action: Runnable) {
            pending.removeAll { it.action === action }
        }

        fun advanceBy(millis: Long) {
            val target = now + millis
            while (true) {
                val due = pending.filter { it.dueAt <= target }.minByOrNull { it.dueAt } ?: break
                pending.remove(due)
                now = due.dueAt
                due.action.run()
            }
            now = target
        }
    }

    /** mode 是 var：测试中途改档即模拟设置页变更，loadResidency 每次都重新读取。 */
    private class Harness(
        var mode: ModelResidency = ModelResidency.RESIDENT,
        var busy: Boolean = false,
        busyRetryDelayMillis: Long = EngineResidency.DEFAULT_BUSY_RETRY_MILLIS,
    ) {
        val scheduler = FakeScheduler()
        var released = false
        val residency = EngineResidency(
            scheduler = scheduler,
            loadResidency = { mode },
            isBusy = { busy },
            releaseEngines = { released = true },
            nowMillis = { scheduler.now },
            busyRetryDelayMillis = busyRetryDelayMillis,
        )
    }

    @Test
    fun `release schedules release after five minutes and fires at the deadline`() {
        val harness = Harness(mode = ModelResidency.FIVE_MINUTES)
        harness.residency.acquire("ime")
        harness.residency.release("ime")
        assertEquals(1, harness.scheduler.pending.size)

        harness.scheduler.advanceBy(299_999L)
        assertFalse(harness.released)

        harness.scheduler.advanceBy(1L)
        assertTrue(harness.released)
    }

    @Test
    fun `immediate residency releases on the next tick`() {
        val harness = Harness(mode = ModelResidency.IMMEDIATE)
        harness.residency.acquire("ime")
        harness.residency.release("ime")
        harness.scheduler.advanceBy(0L)
        assertTrue(harness.released)
    }

    @Test
    fun `resident mode never schedules a release`() {
        val harness = Harness(mode = ModelResidency.RESIDENT)
        harness.residency.acquire("ime")
        harness.residency.release("ime")
        assertEquals(0, harness.scheduler.pending.size)
        harness.scheduler.advanceBy(3_600_000L)
        assertFalse(harness.released)
    }

    @Test
    fun `acquire cancels a pending release`() {
        val harness = Harness(mode = ModelResidency.IMMEDIATE)
        harness.residency.acquire("ime")
        harness.residency.release("ime")
        harness.residency.acquire("ime")
        harness.scheduler.advanceBy(600_000L)
        assertFalse(harness.released)
    }

    @Test
    fun `recording start cancels a pending release`() {
        // 识别开始走 acquire：与上一条同一机制，这里覆盖"面板隐藏后立刻又打开"的时序。
        val harness = Harness(mode = ModelResidency.FIVE_MINUTES)
        harness.residency.acquire("ime")
        harness.residency.release("ime")
        harness.scheduler.advanceBy(240_000L)
        harness.residency.acquire("ime")
        harness.scheduler.advanceBy(240_000L)
        assertFalse(harness.released)
    }

    @Test
    fun `busy recognition defers the release and retries`() {
        val harness = Harness(mode = ModelResidency.IMMEDIATE, busy = true)
        harness.residency.acquire("ime")
        harness.residency.release("ime")

        harness.scheduler.advanceBy(5_000L)
        assertFalse(harness.released)

        harness.busy = false
        harness.scheduler.advanceBy(EngineResidency.DEFAULT_BUSY_RETRY_MILLIS)
        assertTrue(harness.released)
    }

    @Test
    fun `busy retry delay is injectable`() {
        val harness = Harness(
            mode = ModelResidency.IMMEDIATE,
            busy = true,
            busyRetryDelayMillis = 500L,
        )
        harness.residency.acquire("ime")
        harness.residency.release("ime")

        harness.scheduler.advanceBy(499L)
        assertFalse(harness.released)

        harness.busy = false
        harness.scheduler.advanceBy(1L)
        assertTrue(harness.released)
    }

    @Test
    fun `release only fires when the last owner leaves`() {
        val harness = Harness(mode = ModelResidency.IMMEDIATE)
        harness.residency.acquire("ime")
        harness.residency.acquire("server")
        harness.residency.release("ime")
        harness.scheduler.advanceBy(600_000L)
        assertFalse(harness.released)
        assertEquals(1, harness.residency.activeOwnerCount())

        harness.residency.release("server")
        harness.scheduler.advanceBy(0L)
        assertTrue(harness.released)
    }

    @Test
    fun `switching to a longer residency reschedules the pending timer`() {
        val harness = Harness(mode = ModelResidency.FIVE_MINUTES)
        harness.residency.acquire("ime")
        harness.residency.release("ime")

        // 设置变更：5m -> 30m，服务侧收到回调后重新排程。
        harness.mode = ModelResidency.THIRTY_MINUTES
        harness.residency.scheduleIdleRelease()

        harness.scheduler.advanceBy(299_999L)
        assertFalse("旧的 5 分钟定时器应已被取消", harness.released)

        harness.scheduler.advanceBy(1_500_001L)
        assertTrue(harness.released)
    }

    @Test
    fun `switching back to resident cancels the pending release`() {
        val harness = Harness(mode = ModelResidency.FIVE_MINUTES)
        harness.residency.acquire("ime")
        harness.residency.release("ime")

        // 设置变更：5m -> 常驻，重新排程时应取消旧定时器且不再排新表。
        harness.mode = ModelResidency.RESIDENT
        harness.residency.scheduleIdleRelease()
        assertEquals(0, harness.scheduler.pending.size)

        harness.scheduler.advanceBy(600_000L)
        assertFalse(harness.released)
    }
}