package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * punctuation-single-source: "off" no longer lives in punctuation_mode. The master switch
 * (use_punctuation) is the single on/off source; a stored "off" migrates to
 * (switch off, smart) exactly once when settings are read.
 */
class PunctuationSettingsMigrationTest {
    @Test
    fun storedOffMigratesToSwitchOffAndSmart() {
        assertEquals(
            false to PunctuationMode.SMART.code,
            PunctuationSettingsMigration.migrate(true, PunctuationMode.OFF.code),
        )
        assertEquals(
            false to PunctuationMode.SMART.code,
            PunctuationSettingsMigration.migrate(false, PunctuationMode.OFF.code),
        )
    }

    @Test
    fun storedSmartStaysUnchanged() {
        assertEquals(
            true to PunctuationMode.SMART.code,
            PunctuationSettingsMigration.migrate(true, PunctuationMode.SMART.code),
        )
    }

    @Test
    fun otherStoredModesKeepSwitchValue() {
        assertEquals(
            true to PunctuationMode.AUTO.code,
            PunctuationSettingsMigration.migrate(true, PunctuationMode.AUTO.code),
        )
        assertEquals(
            false to PunctuationMode.KEEP.code,
            PunctuationSettingsMigration.migrate(false, PunctuationMode.KEEP.code),
        )
    }

    @Test
    fun missingModeCodeFallsBackToSmart() {
        assertEquals(
            true to PunctuationMode.SMART.code,
            PunctuationSettingsMigration.migrate(true, null),
        )
    }

    @Test
    fun effectivePunctuationModeCoversSwitchAndModeCombinations() {
        assertEquals(
            PunctuationMode.SMART,
            AsrSettings(usePunctuation = true, punctuationMode = PunctuationMode.SMART)
                .effectivePunctuationMode,
        )
        assertEquals(
            PunctuationMode.AUTO,
            AsrSettings(usePunctuation = true, punctuationMode = PunctuationMode.AUTO)
                .effectivePunctuationMode,
        )
        assertEquals(
            PunctuationMode.KEEP,
            AsrSettings(usePunctuation = true, punctuationMode = PunctuationMode.KEEP)
                .effectivePunctuationMode,
        )
        assertEquals(
            PunctuationMode.OFF,
            AsrSettings(usePunctuation = false, punctuationMode = PunctuationMode.SMART)
                .effectivePunctuationMode,
        )
    }

    @Test
    fun defaultModeIsSmartEverywhere() {
        assertEquals(PunctuationMode.SMART, AsrSettings().punctuationMode)
        assertEquals(PunctuationMode.SMART, PunctuationMode.fromCode(null))
        assertEquals(PunctuationMode.SMART, PunctuationMode.fromCode("unknown"))
    }
}
