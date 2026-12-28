package org.fcitx.fcitx5.android.voice

import android.util.Log
import java.util.Locale

internal class TextPostProcessor(
    private var punctuation: PunctuationProcessor?,
    private val settings: AsrSettings,
) {
    fun init() {
        // KEEP and OFF modes never touch the punctuation model: skip loading it entirely.
        if (settings.effectivePunctuationMode == PunctuationMode.OFF ||
            settings.effectivePunctuationMode == PunctuationMode.KEEP
        ) return
        val active = punctuation ?: return
        try {
            active.init()
        } catch (error: Throwable) {
            Log.w(TAG, "PUNCTUATION_INIT_FAILED", error)
            punctuation = null
        }
    }

    fun process(raw: String): String {
        if (raw.isBlank()) return ""
        val rules = correctionRules()
        val mode = settings.effectivePunctuationMode
        if (mode == PunctuationMode.OFF) {
            val stripped = TextNormalizer.stripPunctuation(raw)
            return applyCapitalization(TextNormalizer.normalize(stripped, rules))
        }
        if (mode == PunctuationMode.KEEP) {
            // Keep the punctuation already produced by ASR; never call the punctuation model
            // and never append a sentence-ending period.
            val kept = TextNormalizer.normalize(raw, rules)
            return applyCapitalization(TextNormalizer.stripTrailingPeriod(kept))
        }

        val cleaned = TextNormalizer.normalize(raw, rules)
        val unpunctuated = TextNormalizer.stripPunctuation(cleaned)
        if (unpunctuated.isEmpty()) return ""

        val containsHan = TextNormalizer.containsHan(unpunctuated)
        if (!containsHan && !unpunctuated.any { it.isWhitespace() }) {
            // Single Latin words are inserted into code, chats, or fields where a forced
            // trailing sentence period is unwanted.
            return applyCapitalization(cleaned.trimEnd('.', '。').trimEnd())
        }

        val activePunctuation = punctuation
        val punctuated = when {
            activePunctuation == null -> cleaned
            !containsHan -> {
                // Keep English punctuation and casing already produced by ASR (ITN). Only fall
                // back to CT-Transformer for long unpunctuated English, mapping Chinese marks.
                if (TextNormalizer.hasSentencePunctuation(cleaned)) {
                    cleaned
                } else {
                    val words = unpunctuated.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    if (words.size < 3) {
                        cleaned
                    } else {
                        val fromModel = TextNormalizer.toEnglishPunctuation(activePunctuation.addPunctuation(unpunctuated))
                        TextNormalizer.normalize(fromModel, rules)
                    }
                }
            }

            else -> {
                val fromModel = activePunctuation.addPunctuation(unpunctuated)
                TextNormalizer.normalize(if (mode == PunctuationMode.SMART) tidySmartPunctuation(fromModel) else fromModel, rules)
            }
        }
        return applyCapitalization(finalizePunctuation(punctuated, containsHan))
    }

    /**
     * By default no sentence-ending period is inserted, matching voice-input conventions.
     * When the user opts in, SMART mode adds/keeps a period only for a complete Chinese
     * sentence (at least 8 content characters or an internal clause comma).
     */
    private fun finalizePunctuation(text: String, containsHan: Boolean): String {
        val trimmed = text.trim()
        if (!settings.sentenceEndPeriod || settings.effectivePunctuationMode != PunctuationMode.SMART || !containsHan) {
            return TextNormalizer.stripTrailingPeriod(trimmed)
        }
        val contentLength = trimmed.count { !it.isWhitespace() && it !in "，。！？；：、,.!?;:" }
        val hasClause = trimmed.contains('，') || trimmed.contains(',')
        val completeSentence = contentLength >= 8 || hasClause
        return when {
            !completeSentence -> TextNormalizer.stripTrailingPeriod(trimmed)
            trimmed.endsWith('。') || trimmed.endsWith('！') || trimmed.endsWith('？') -> trimmed
            else -> "$trimmed。"
        }
    }

    fun release() {
        val mode = settings.effectivePunctuationMode
        if (mode != PunctuationMode.OFF && mode != PunctuationMode.KEEP) punctuation?.release()
        punctuation = null
    }

    /** In SMART mode, keep full-width Han punctuation adjacent to Han characters and avoid duplicate trailing marks. */
    private fun tidySmartPunctuation(text: String): String {
        var result = text
            .replace(Regex("""\s+([，。！？；：、])"""), "$1")
            .replace(Regex("""([，。！？；：、])\s+"""), "$1")
        result = result.replace(Regex("""([。！？])[。！？]+"""), "$1")
        return result.trim()
    }

    private fun applyCapitalization(text: String): String = when (settings.capitalization) {
        CapitalizationMode.AS_SPOKEN -> text
        CapitalizationMode.SENTENCE -> capitalizeSentences(text)
        CapitalizationMode.LOWERCASE -> text.lowercase(Locale.ROOT)
        CapitalizationMode.UPPERCASE -> text.uppercase(Locale.ROOT)
    }

    private fun capitalizeSentences(text: String): String {
        val builder = StringBuilder(text)
        var shouldCapitalize = true
        for (i in builder.indices) {
            val ch = builder[i]
            if (shouldCapitalize && ch.isLetter()) {
                val upper = ch.uppercaseChar()
                builder[i] = upper
                shouldCapitalize = false
            } else if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                shouldCapitalize = true
            } else if (!ch.isWhitespace()) {
                shouldCapitalize = false
            }
        }
        return builder.toString()
    }

    private fun correctionRules(): List<CorrectionRule> =
        if (settings.useAutoCorrection) settings.correctionRules else emptyList()

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
    }
}
