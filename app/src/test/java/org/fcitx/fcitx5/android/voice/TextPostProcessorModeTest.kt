package org.fcitx.fcitx5.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPostProcessorModeTest {
    private class FakePunctuation(private val suffix: String = "。") : PunctuationProcessor("") {
        var calls = 0
        override fun addPunctuation(text: String): String {
            calls++
            return "$text$suffix"
        }
    }

    @Test
    fun offModeStripsPunctuationAndSkipsModel() {
        val fake = FakePunctuation()
        val settings = AsrSettings(punctuationMode = PunctuationMode.OFF)
        assertEquals(PunctuationMode.OFF, settings.effectivePunctuationMode)
        val processor = TextPostProcessor(fake, settings)
        val output = processor.process("你好，世界。今天天气很好。")
        assertEquals("你好世界今天天气很好", output)
        assertEquals(0, fake.calls)
    }

    @Test
    fun defaultKeepModeKeepsPunctuationButNotTrailingPeriod() {
        val fake = FakePunctuation()
        val settings = AsrSettings()
        assertEquals(PunctuationMode.KEEP, settings.punctuationMode)
        assertEquals(PunctuationMode.KEEP, settings.effectivePunctuationMode)
        val processor = TextPostProcessor(fake, settings)
        assertEquals("今天天气很好", processor.process("今天天气很好。"))
        assertEquals("真的吗？", processor.process("真的吗？"))
        assertEquals("好的！", processor.process("好的！"))
        assertEquals("完成", processor.process("完成；"))
        assertEquals("你好，世界。今天天气很好", processor.process("你好，世界。今天天气很好。"))
        assertEquals(0, fake.calls)
    }

    @Test
    fun offModeRemovesPunctuationCombinationsAndTrailingSpaces() {
        val fake = FakePunctuation()
        val processor = TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.OFF))
        assertEquals("真的吗", processor.process("真的吗！？"))
        assertEquals("太好了", processor.process("太好了。。。 "))
        assertEquals("真的吗", processor.process("真的吗。 。 。 "))
        assertEquals("Hello world", processor.process("Hello world....  "))
        assertEquals("你好世界", processor.process("你好。 ... 世界"))
        assertEquals("完成任务", processor.process("完成任务; "))
        assertEquals(0, fake.calls)
    }

    @Test
    fun usePunctuationFalseForcesOffMode() {
        val settings = AsrSettings(usePunctuation = false, punctuationMode = PunctuationMode.AUTO)
        assertEquals(PunctuationMode.OFF, settings.effectivePunctuationMode)
    }

    @Test
    fun capitalizationModesAreApplied() {
        val fake = FakePunctuation()
        assertEquals(
            "hello world this is a test",
            TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.SMART, capitalization = CapitalizationMode.LOWERCASE)).process("Hello world this is a test"),
        )
        assertEquals(
            "HELLO WORLD THIS IS A TEST",
            TextPostProcessor(FakePunctuation(), AsrSettings(punctuationMode = PunctuationMode.SMART, capitalization = CapitalizationMode.UPPERCASE))
                .process("hello world this is a test"),
        )
        val sentence = TextPostProcessor(FakePunctuation(), AsrSettings(punctuationMode = PunctuationMode.SMART, capitalization = CapitalizationMode.SENTENCE))
            .process("hello world. how are you today")
        assertTrue(sentence.startsWith("Hello") && sentence.contains("How"))
    }

    @Test
    fun smartPunctuationRemovesSpacesBeforeHanPunctuation() {
        val fake = object : PunctuationProcessor("") {
            override fun addPunctuation(text: String): String = "今天 天气 很好 ， 适合 散步 。"
        }
        val output = TextPostProcessor(fake, AsrSettings(punctuationMode = PunctuationMode.SMART)).process("今天天气很好适合散步")
        assertEquals("今天天气很好，适合散步", output)
    }
}
