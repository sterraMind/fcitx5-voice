package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugRecorderMetaTest {

    private fun summary(modelSwitchMs: Long?) = DebugRecordingSummary(
        id = "20261231-100000-1234",
        createdAtMs = 1_700_000_000_000L,
        durationMs = 2_500L,
        modelId = "sense-voice",
        languageCode = "zh",
        provider = "cpu",
        recognitionText = "你好",
        rawText = "你好",
        modelSwitchMs = modelSwitchMs,
    )

    @Test
    fun modelSwitchMsIsWrittenAndReadBack() {
        val meta = DebugRecorder.buildMetaJson(summary(modelSwitchMs = 42L), sampleRate = 16000, audioSaved = true)
        assertTrue(meta.contains("\"modelSwitchMs\": 42,"))
        assertEquals(42L, DebugRecorder.parseModelSwitchMs(meta))
    }

    @Test
    fun modelSwitchMsIsOmittedWhenNotRecorded() {
        val meta = DebugRecorder.buildMetaJson(summary(modelSwitchMs = null), sampleRate = 16000, audioSaved = false)
        assertFalse(meta.contains("modelSwitchMs"))
        assertNull(DebugRecorder.parseModelSwitchMs(meta))
    }
}
