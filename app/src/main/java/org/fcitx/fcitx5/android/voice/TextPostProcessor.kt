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
        var result = text
        val activePunctuation = punctuation
        if (activePunctuation != null) {
            result = TextNormalizer.stripPunctuation(result)
        }
        result = TextNormalizer.normalize(result, correctionRules())
        if (activePunctuation != null) {
            result = TextNormalizer.normalize(activePunctuation.addPunctuation(result), correctionRules())
        }
        return result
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
