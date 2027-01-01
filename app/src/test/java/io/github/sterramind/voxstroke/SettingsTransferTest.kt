package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTransferTest {
    @Test
    fun exportAndParseRoundTripsAllSettings() {
        val asr = AsrSettings(
            language = RecognitionLanguage.MANDARIN,
            useInverseTextNormalization = false,
            vadThreshold = 0.4f,
            vadMinSilenceSeconds = 1f,
            modelId = "custom-model",
            usePunctuation = true,
            useAutoCorrection = true,
            correctionRules = listOf(
                CorrectionRule("open spec", "OpenSpec"),
                CorrectionRule("foo=>bar", "baz"),
            ),
            punctuationMode = PunctuationMode.SMART,
            capitalization = CapitalizationMode.SENTENCE,
            provider = "nnapi",
            numThreads = 3,
            audioSource = AudioSourceMode.VOICE_COMMUNICATION,
            echoCancellation = false,
            debugModeEnabled = true,
            debugSaveAudio = false,
        )
        val llm = LlmSettings(
            enabled = true,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "sk-test",
            model = "gpt-4o-mini",
        )
        val remote = RemoteAsrSettings(
            enabled = true,
            baseUrl = "http://100.64.0.8:8765",
            token = "tailnet-token",
        )
        val json = SettingsTransfer.exportToJson(asr, UiTheme.DARK, UiLanguage.CHINESE, llm, remote)
        val parsed = SettingsTransfer.parse(json)
        assertEquals(asr, parsed.asr)
        assertEquals(UiTheme.DARK, parsed.uiTheme)
        assertEquals(UiLanguage.CHINESE, parsed.uiLanguage)
        assertEquals(llm, parsed.llm)
        assertEquals(remote, parsed.remote)
    }

    @Test
    fun parseToleratesMissingOptionalFields() {
        val parsed = SettingsTransfer.parse("""{"asr":{"language":"en"}}""")
        assertEquals(RecognitionLanguage.ENGLISH, parsed.asr.language)
        assertEquals(PunctuationMode.SMART, parsed.asr.punctuationMode)
        assertEquals(AudioSourceMode.VOICE_RECOGNITION, parsed.asr.audioSource)
        assertTrue(parsed.asr.echoCancellation)
        assertTrue(parsed.asr.correctionRules.isEmpty())
        assertEquals(LlmSettings(), parsed.llm)
        assertEquals(RemoteAsrSettings(), parsed.remote)
        assertEquals(UiTheme.SYSTEM, parsed.uiTheme)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsNonObjectJson() {
        SettingsTransfer.parse("[]")
    }

    @Test
    fun jsonRoundTripsNestedValues() {
        val value = jsonObject(
            "text" to "引号\" 换行\n 斜杠\\",
            "count" to 42,
            "ratio" to 0.25,
            "flag" to true,
            "list" to listOf("a", 1, null),
        )
        val parsed = Json.parse(Json.stringify(value)) as Map<*, *>
        assertEquals("引号\" 换行\n 斜杠\\", parsed["text"])
        assertEquals(42L, parsed["count"])
        assertEquals(0.25, parsed["ratio"])
        assertEquals(true, parsed["flag"])
        assertEquals(listOf("a", 1L, null), parsed["list"])
    }
}
