package org.fcitx.fcitx5.android.voice

internal data class CorrectionRule(val from: String, val to: String)

/**
 * Deterministic text cleanup and user-defined replacement rules for offline auto-correction.
 * No network access and no fabricated dictionary entries.
 */
internal object TextNormalizer {
    private val PUNCTUATION = Regex("[，。！？、；：,.!?;:…]+")
    private val CJK = "\\p{IsHan}"
    private val CJK_TO_CJK_SPACE = Regex("($CJK)[ \\t]+($CJK)")
    private val CJK_TO_ASCII_SPACE = Regex("($CJK)([A-Za-z])")
    private val ASCII_TO_CJK_SPACE = Regex("([A-Za-z])($CJK)")
    private val DIGIT_TO_CJK_SPACE = Regex("([0-9])[ \\t]+($CJK)")
    private val CJK_TO_DIGIT_SPACE = Regex("($CJK)[ \\t]+([0-9])")
    private val MULTIPLE_SPACES = Regex("[ \\t]{2,}")
    private val REPEATED_PUNCTUATION = Regex("([，。！？、；：,.!?;:])\\1+")
    private val CJK_PUNCTUATION = "[，。！？、；：]"
    private val SPACE_BEFORE_CJK_PUNCTUATION = Regex("[ \\t]+($CJK_PUNCTUATION)")
    private val SPACE_AFTER_CJK_PUNCTUATION = Regex("($CJK_PUNCTUATION)[ \\t]+")
    private val TRAILING_COMMA = Regex("[，、,;；:：]+$")

    fun normalize(text: String, rules: List<CorrectionRule> = emptyList()): String {
        if (text.isBlank()) return ""
        var result = text
            .replace('\u00a0', ' ')
            .replace('\u3000', ' ')
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
        if (rules.isNotEmpty()) result = applyRules(result, rules)
        result = result
            .replace(REPEATED_PUNCTUATION, "$1")
            .replace(SPACE_BEFORE_CJK_PUNCTUATION, "$1")
            .replace(SPACE_AFTER_CJK_PUNCTUATION, "$1")
            .replace(TRAILING_COMMA, "")
        while (true) {
            val collapsed = result.replace(CJK_TO_CJK_SPACE, "$1$2")
            if (collapsed == result) break
            result = collapsed
        }
        result = result
            .replace(DIGIT_TO_CJK_SPACE, "$1$2")
            .replace(CJK_TO_DIGIT_SPACE, "$1$2")
            .replace(CJK_TO_ASCII_SPACE, "$1 $2")
            .replace(ASCII_TO_CJK_SPACE, "$1 $2")
            .replace(MULTIPLE_SPACES, " ")
            .trim()
        return result
    }

    private val INLINE_DOT = Regex("(\\p{Alnum})\\.(\\p{Alnum})")
    private const val DOT_PLACEHOLDER = "\u0001"

    /**
     * Removes punctuation already emitted by ASR so the punctuation model can restore it
     * without producing duplicate marks. Dots inside decimals, versions or domains
     * (e.g. 1.2.3, example.com) are preserved.
     */
    fun stripPunctuation(text: String): String {
        val protectedText = protectInlineDots(text)
        return protectedText
            .replace(PUNCTUATION, " ")
            .replace(MULTIPLE_SPACES, " ")
            .trim()
            .replace(DOT_PLACEHOLDER, ".")
    }

    private fun protectInlineDots(text: String): String {
        var current = text
        while (true) {
            val next = current.replace(INLINE_DOT, "$1$DOT_PLACEHOLDER$2")
            if (next == current) return current
            current = next
        }
    }

    /** Idempotent mode pass so text also behaves sensibly when the punctuation model is absent. */
    fun applyPunctuationMode(text: String, mode: PunctuationMode): String = when (mode) {
        PunctuationMode.OFF -> stripPunctuation(text)
        PunctuationMode.KEEP -> stripTrailingPeriod(text.trim())
        PunctuationMode.AUTO -> text.trim()
        PunctuationMode.SMART -> text
            .replace(Regex("""\s+([，。！？；：、])"""), "$1")
            .replace(Regex("""([，。！？；：、])\s+"""), "$1")
            .replace(Regex("""([。！？])[。！？]+"""), "$1")
            .trim()
    }

    /** Removes a trailing sentence period so voice input does not end with an auto-added "。". */
    fun stripTrailingPeriod(text: String): String = text.trimEnd().trimEnd('。', '.').trimEnd()

    fun capitalize(text: String, mode: CapitalizationMode): String = when (mode) {
        CapitalizationMode.AS_SPOKEN -> text
        CapitalizationMode.LOWERCASE -> text.lowercase(java.util.Locale.ROOT)
        CapitalizationMode.UPPERCASE -> text.uppercase(java.util.Locale.ROOT)
        CapitalizationMode.SENTENCE -> {
            val builder = StringBuilder(text)
            var shouldCapitalize = true
            for (i in builder.indices) {
                val ch = builder[i]
                if (shouldCapitalize && ch.isLetter()) {
                    builder[i] = ch.uppercaseChar()
                    shouldCapitalize = false
                } else if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                    shouldCapitalize = true
                } else if (!ch.isWhitespace()) {
                    shouldCapitalize = false
                }
            }
            builder.toString()
        }
    }

    private val HAN_REGEX = Regex("\\p{IsHan}")
    private val SENTENCE_PUNCTUATION = Regex("[，。！？,.!?]")
    private val SPACE_BEFORE_ASCII_PUNCTUATION = Regex("[ \\t]+([,.!?;:])")
    private val ASCII_PUNCTUATION_NO_SPACE = Regex("([,.!?])(?=[A-Za-z])")

    fun containsHan(text: String): Boolean = HAN_REGEX.containsMatchIn(text)

    fun hasSentencePunctuation(text: String): Boolean = SENTENCE_PUNCTUATION.containsMatchIn(text)

    fun toEnglishPunctuation(text: String): String = text
        .replace("，", ", ")
        .replace("、", ", ")
        .replace("。", ". ")
        .replace("；", "; ")
        .replace("：", ": ")
        .replace("？", "? ")
        .replace("！", "! ")
        .replace(SPACE_BEFORE_ASCII_PUNCTUATION, "$1")
        .replace(ASCII_PUNCTUATION_NO_SPACE, "$1 ")
        .replace(MULTIPLE_SPACES, " ")
        .trim()
        .replace(TRAILING_COMMA, "")
        .trim()

    fun applyRules(text: String, rules: List<CorrectionRule>): String =
        rules.sortedByDescending { it.from.length }.fold(text) { current, rule ->
            if (rule.from.isEmpty()) current else current.replace(rule.from, rule.to)
        }

    /** Parses user rules in `source=>replacement` or `source=replacement` format, one per line. */
    fun parseRules(raw: String): List<CorrectionRule> = raw.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val arrowIndex = line.indexOf("=>")
            val (from, to) = if (arrowIndex >= 0) {
                line.substring(0, arrowIndex).trim() to line.substring(arrowIndex + 2).trim()
            } else {
                val equalsIndex = line.indexOf('=')
                if (equalsIndex < 0) return@mapNotNull null
                line.substring(0, equalsIndex).trim() to line.substring(equalsIndex + 1).trim()
            }
            if (from.isEmpty()) null else CorrectionRule(from, to)
        }
        .toList()
}
