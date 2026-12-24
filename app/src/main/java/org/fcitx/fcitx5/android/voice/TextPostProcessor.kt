package org.fcitx.fcitx5.android.voice

import android.util.Log

internal class TextPostProcessor(
    private var punctuation: PunctuationProcessor?,
    private val settings: AsrSettings,
) {
    fun init() {
        val active = punctuation ?: return
        try {
            active.init()
        } catch (error: Throwable) {
            Log.w(TAG, "PUNCTUATION_INIT_FAILED", error)
            punctuation = null
        }
    }

    fun process(text: String): String {
        if (text.isBlank()) return ""
        val rules = correctionRules()
        val cleaned = TextNormalizer.normalize(text, rules)
        val unpunctuated = TextNormalizer.stripPunctuation(cleaned)
        if (unpunctuated.isEmpty()) return ""

        val containsHan = TextNormalizer.containsHan(unpunctuated)
        if (!containsHan && !unpunctuated.any { it.isWhitespace() }) {
            // Single Latin words are inserted into code, chats, or fields where a forced
            // trailing sentence period is unwanted.
            return cleaned.trimEnd('.', '。').trimEnd()
        }

        val activePunctuation = punctuation ?: return cleaned
        if (!containsHan) {
            // Keep English punctuation and casing already produced by ASR (ITN). Only fall
            // back to CT-Transformer for long unpunctuated English, mapping Chinese marks.
            if (TextNormalizer.hasSentencePunctuation(cleaned)) return cleaned
            val words = unpunctuated.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size < 3) return cleaned
            val punctuated = TextNormalizer.toEnglishPunctuation(activePunctuation.addPunctuation(unpunctuated))
            return TextNormalizer.normalize(punctuated, rules)
        }

        val punctuated = activePunctuation.addPunctuation(unpunctuated)
        return TextNormalizer.normalize(punctuated, rules)
    }

    fun release() {
        punctuation?.release()
        punctuation = null
    }

    private fun correctionRules(): List<CorrectionRule> =
        if (settings.useAutoCorrection) settings.correctionRules else emptyList()

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
    }
}
