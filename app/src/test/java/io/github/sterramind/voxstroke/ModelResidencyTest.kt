package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 模型驻留档位的解析与默认值（openspec model-residency-setting 第 1 项）。 */
class ModelResidencyTest {
    @Test
    fun `default residency is resident`() {
        assertEquals(ModelResidency.RESIDENT, ModelResidency.DEFAULT)
    }

    @Test
    fun `fromCode parses all four persisted values`() {
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode("resident"))
        assertEquals(ModelResidency.IMMEDIATE, ModelResidency.fromCode("immediate"))
        assertEquals(ModelResidency.FIVE_MINUTES, ModelResidency.fromCode("5m"))
        assertEquals(ModelResidency.THIRTY_MINUTES, ModelResidency.fromCode("30m"))
    }

    @Test
    fun `fromCode falls back to resident for unknown or missing values`() {
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode(null))
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode(""))
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode("1h"))
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode("RESIDENT"))
    }

    @Test
    fun `idle millis match the design table`() {
        assertEquals(null, ModelResidency.RESIDENT.idleMillis)
        assertEquals(0L, ModelResidency.IMMEDIATE.idleMillis)
        assertEquals(300_000L, ModelResidency.FIVE_MINUTES.idleMillis)
        assertEquals(1_800_000L, ModelResidency.THIRTY_MINUTES.idleMillis)
    }

    @Test
    fun `every entry round-trips through its code`() {
        for (entry in ModelResidency.entries) {
            assertEquals(entry, ModelResidency.fromCode(entry.code))
        }
    }
}