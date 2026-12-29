package io.github.sterramind.voxstroke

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
            voxstroke=voxstroke
            invalid line
            =>empty source
            """.trimIndent(),
        )
        assertEquals(listOf(CorrectionRule("SenseVoice", "SenseVoice"), CorrectionRule("voxstroke", "voxstroke")), rules)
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


    private class FakePunctuation(
        private val transform: (String) -> String,
    ) : PunctuationProcessor("") {
        var calls = 0
        override fun addPunctuation(text: String): String {
            calls++
            return transform(text)
        }
    }

    @Test
    fun singleEnglishWordDoesNotGetForcedPeriod() {
        val fake = FakePunctuation { "$it。" }
        val processor = TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.SMART))
        assertEquals("Hello", processor.process("Hello."))
        assertEquals("Python", processor.process("Python."))
        assertEquals(0, fake.calls)
    }

    @Test
    fun englishSentenceKeepsAsrPunctuationAndCasing() {
        val fake = FakePunctuation { "$it。" }
        val processor = TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.SMART))
        val sentence = "The tribal chieftain called for the boy and presented him with 50 pieces of code."
        assertEquals(
            "The tribal chieftain called for the boy and presented him with 50 pieces of code",
            processor.process(sentence),
        )
        assertEquals(0, fake.calls)
    }

    @Test
    fun longUnpunctuatedEnglishUsesEnglishPunctuationMarks() {
        val fake = FakePunctuation { "hello world，this is a test。" }
        val processor = TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.SMART))
        assertEquals("hello world, this is a test", processor.process("hello world this is a test"))
        assertEquals(1, fake.calls)
        assertEquals("hello, world.", TextNormalizer.toEnglishPunctuation("hello，world。"))
    }

    @Test
    fun chineseAndMixedSpeechUsePunctuationModelAndSpacing() {
        val fake = FakePunctuation { "帮我把这个python函数改成异步的，顺便检查一下API的timeout设置。" }
        val processor = TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.SMART))
        assertEquals(
            "帮我把这个 python 函数改成异步的，顺便检查一下 API 的 timeout 设置",
            processor.process("帮我把这个python函数改成异步的，顺便检查一下API的time out设置。"),
        )
        assertEquals(1, fake.calls)
    }

    @Test
    fun defaultKeepModePreservesPunctuationWithoutTrailingPeriod() {
        val fake = FakePunctuation { "$it。" }
        val settings = AsrSettings()
        assertEquals(PunctuationMode.KEEP, settings.punctuationMode)
        assertEquals(PunctuationMode.KEEP, settings.effectivePunctuationMode)
        val processor = TextPostProcessor(fake, settings)
        assertEquals("你好，世界。今天天气很好", processor.process("你好，世界。今天天气很好。"))
        assertEquals("真的吗？", processor.process("真的吗？"))
        assertEquals("Hello", processor.process("Hello."))
        assertEquals(0, fake.calls)
    }

    @Test
    fun legacyMemoryLexiconEntriesMergeIntoCorrectionRules() {
        val settings = AsrSettings.fromStoredValues(
            languageCode = "auto",
            useInverseTextNormalization = true,
            vadThreshold = 0.25f,
            vadMinSilenceSeconds = 0.7f,
            correctionRules = "open spec=>OpenSpec",
            memoryLexicon = "open spec=>OpenSpec\nfoo=>bar",
        )
        assertEquals(
            listOf(CorrectionRule("open spec", "OpenSpec"), CorrectionRule("foo", "bar")),
            settings.correctionRules,
        )
    }

    @Test
    fun customAutoCorrectionRuleAppliesWhenEnabled() {
        val settings = AsrSettings(correctionRules = listOf(CorrectionRule("time out", "timeout")))
        val fake = FakePunctuation { it }
        val processor = TextPostProcessor(fake, settings)
        assertEquals("检查一下 timeout 设置", TextNormalizer.normalize("检查一下 time out 设置", settings.correctionRules))
        assertTrue(settings.useAutoCorrection)
    }
}
