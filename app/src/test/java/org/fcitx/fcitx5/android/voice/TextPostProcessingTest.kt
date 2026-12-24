package org.fcitx.fcitx5.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPostProcessingTest {
    @Test
    fun normalizeCleansSpacingAndRepeatedPunctuation() {
        assertEquals("你好，世界", TextNormalizer.normalize("你好 ，  世界，，"))
        assertEquals("我用 AI 写代码", TextNormalizer.normalize("我用AI写代码"))
        assertEquals("2026年", TextNormalizer.normalize("2026 年"))
    }

    @Test
    fun normalizeAppliesCustomRulesLongestFirst() {
        val rules = listOf(
            CorrectionRule("小爱", "小艾"),
            CorrectionRule("小爱同学", "小艾同学"),
        )
        assertEquals("小艾同学", TextNormalizer.normalize("小爱同学", rules))
    }

    @Test
    fun parseRulesSupportsBothSeparatorsAndComments() {
        val rules = TextNormalizer.parseRules(
            """
            # comments are ignored
            SenseVoice=>SenseVoice
            fcitx5=fcitx5
            invalid line
            =>empty source
            """.trimIndent(),
        )
        assertEquals(listOf(CorrectionRule("SenseVoice", "SenseVoice"), CorrectionRule("fcitx5", "fcitx5")), rules)
    }

    @Test
    fun stripPunctuationPreparesTextForPunctuationModel() {
        assertEquals("我们都是木头人 不会说话不会动", TextNormalizer.stripPunctuation("我们都是木头人，不会说话不会动。"))
    }

    @Test
    fun customManifestParsesFamilyAndChecksums() {
        val json = """
            {
              "id": "sensevoice-custom",
              "displayName": "My SenseVoice",
              "family": "SENSE_VOICE",
              "languages": "zh,en",
              "license": "Apache-2.0",
              "sourceUrl": "https://example.com/model",
              "files": {
                "model": "model.int8.onnx",
                "tokens": "tokens.txt",
                "vad": "silero_vad.onnx"
              },
              "checksums": {
                "model": "${"a".repeat(64)}"
              }
            }
        """.trimIndent()
        val manifest = CustomModelManifest.parse(json)
        assertEquals("sensevoice-custom", manifest.definition.id)
        assertEquals(ModelFamily.SENSE_VOICE, manifest.definition.family)
        assertEquals(3, manifest.definition.files.size)
        assertEquals("a".repeat(64), manifest.checksums["model"])
        assertEquals("a".repeat(64), manifest.definition.checksums["model"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun customManifestRejectsPathTraversal() {
        CustomModelManifest.parse(
            """
            {
              "id": "bad-model",
              "family": "SENSE_VOICE",
              "license": "Apache-2.0",
              "sourceUrl": "https://example.com",
              "files": {
                "model": "../model.onnx",
                "tokens": "tokens.txt",
                "vad": "silero_vad.onnx"
              }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun asrSettingsRoundTripsModelAndPostProcessing() {
        val settings = AsrSettings.fromStoredValues(
            languageCode = "en",
            useInverseTextNormalization = true,
            vadThreshold = 0.25f,
            vadMinSilenceSeconds = 0.7f,
            modelId = "custom-model",
            usePunctuation = false,
            useAutoCorrection = true,
            correctionRules = "foo=>bar\nbaz=>qux",
        )
        assertEquals("custom-model", settings.modelId)
        assertEquals(false, settings.usePunctuation)
        assertEquals(listOf(CorrectionRule("foo", "bar"), CorrectionRule("baz", "qux")), settings.correctionRules)
        assertTrue(settings.useAutoCorrection)
    }
}
