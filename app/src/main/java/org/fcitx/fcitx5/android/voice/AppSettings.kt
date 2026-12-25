package org.fcitx.fcitx5.android.voice

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import java.util.Locale

internal enum class UiLanguage(val code: String) {
    SYSTEM("system"),
    CHINESE("zh"),
    ENGLISH("en"),
    JAPANESE("ja"),
    KOREAN("ko");

    fun localeOrNull(): Locale? = when (this) {
        SYSTEM -> null
        CHINESE -> Locale.SIMPLIFIED_CHINESE
        ENGLISH -> Locale.ENGLISH
        JAPANESE -> Locale.JAPANESE
        KOREAN -> Locale.KOREAN
    }

    companion object {
        fun fromCode(code: String?): UiLanguage = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

// Per-app language is owned by AppCompat: framework LocaleManager on API 33+, its own storage below.
internal fun UiLanguage.toLocaleList(): LocaleListCompat =
    localeOrNull()?.let { LocaleListCompat.create(it) } ?: LocaleListCompat.getEmptyLocaleList()

internal fun currentUiLanguage(context: Context): UiLanguage {
    val locale = LocaleManagerCompat.getApplicationLocales(context).get(0) ?: return UiLanguage.SYSTEM
    return UiLanguage.entries.firstOrNull { it.localeOrNull()?.language == locale.language } ?: UiLanguage.SYSTEM
}

internal enum class UiTheme(val code: String, val appCompatMode: Int, val nightMode: Int?) {
    SYSTEM("system", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, null),
    LIGHT("light", AppCompatDelegate.MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_NO),
    DARK("dark", AppCompatDelegate.MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_YES);

    companion object {
        fun fromCode(code: String?): UiTheme = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

/**
 * Builds a themed + localized context for IME panel inflation.
 *
 * Must be derived from the service/activity context (which owns the display's ResourcesImpl),
 * never from `applicationContext.createConfigurationContext`, because application-level contexts
 * can produce a CompatibilityInfo scale (e.g. 0.75 -> 420dpi on a 560dpi display) and mis-layout the panel.
 */
internal fun wrapUiTheme(context: Context): Context {
    val appContext = context.applicationContext ?: context
    val config = Configuration(context.resources.configuration)
    val explicitNightMode = AppSettings(appContext).loadUiTheme().nightMode
    val nightMode = explicitNightMode
        ?: (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            .takeIf { it != Configuration.UI_MODE_NIGHT_UNDEFINED }
        ?: Configuration.UI_MODE_NIGHT_NO
    config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
    config.fontScale = context.resources.configuration.fontScale
    val locales = LocaleManagerCompat.getApplicationLocales(appContext)
    if (!locales.isEmpty) {
        config.setLocales(android.os.LocaleList.forLanguageTags(locales.toLanguageTags()))
    }
    val created = context.createConfigurationContext(config)
    val baseMetrics = context.resources.displayMetrics
    val themedConfig = if (created.resources.displayMetrics.densityDpi != baseMetrics.densityDpi) {
        config.densityDpi = baseMetrics.densityDpi
        context.createConfigurationContext(config)
    } else {
        created
    }
    return android.view.ContextThemeWrapper(themedConfig, R.style.Theme_Fcitx5SenseVoice_Settings)
}

internal enum class RecognitionLanguage(val code: String) {
    AUTO("auto"),
    MANDARIN("zh"),
    CANTONESE("yue"),
    ENGLISH("en"),
    JAPANESE("ja"),
    KOREAN("ko");

    companion object {
        fun fromCode(code: String?): RecognitionLanguage = entries.firstOrNull { it.code == code } ?: AUTO
    }
}

internal enum class PunctuationMode(val code: String) {
    AUTO("auto"),
    SMART("smart"),
    OFF("off");

    companion object {
        fun fromCode(code: String?): PunctuationMode =
            entries.firstOrNull { it.code == code } ?: SMART
    }
}

internal enum class CapitalizationMode(val code: String) {
    AS_SPOKEN("as_spoken"),
    SENTENCE("sentence"),
    LOWERCASE("lowercase"),
    UPPERCASE("uppercase");

    companion object {
        fun fromCode(code: String?): CapitalizationMode =
            entries.firstOrNull { it.code == code } ?: AS_SPOKEN
    }
}

internal data class AsrSettings(
    val language: RecognitionLanguage = RecognitionLanguage.AUTO,
    val useInverseTextNormalization: Boolean = true,
    val vadThreshold: Float = DEFAULT_VAD_THRESHOLD,
    val vadMinSilenceSeconds: Float = DEFAULT_VAD_MIN_SILENCE_SECONDS,
    val modelId: String = BundledModels.SENSE_VOICE.id,
    val usePunctuation: Boolean = true,
    val useAutoCorrection: Boolean = true,
    val correctionRules: List<CorrectionRule> = emptyList(),
    val punctuationMode: PunctuationMode = PunctuationMode.SMART,
    val capitalization: CapitalizationMode = CapitalizationMode.AS_SPOKEN,
    val provider: String = "cpu",
    val numThreads: Int = 2,
    val debugModeEnabled: Boolean = false,
    val debugSaveAudio: Boolean = true,
) {
    val effectivePunctuationMode: PunctuationMode
        get() = if (!usePunctuation) PunctuationMode.OFF else punctuationMode

    companion object {
        const val DEFAULT_VAD_THRESHOLD = 0.25f
        const val DEFAULT_VAD_MIN_SILENCE_SECONDS = 0.7f
        val DEFAULT = AsrSettings()

        fun fromStoredValues(
            languageCode: String?,
            useInverseTextNormalization: Boolean,
            vadThreshold: Float,
            vadMinSilenceSeconds: Float,
            modelId: String? = BundledModels.SENSE_VOICE.id,
            usePunctuation: Boolean = true,
            useAutoCorrection: Boolean = true,
            correctionRules: String? = "",
            punctuationModeCode: String? = PunctuationMode.SMART.code,
            capitalizationCode: String? = CapitalizationMode.AS_SPOKEN.code,
            provider: String? = "cpu",
            numThreads: Int = 2,
            debugModeEnabled: Boolean = false,
            debugSaveAudio: Boolean = true,
        ): AsrSettings = AsrSettings(
            language = RecognitionLanguage.fromCode(languageCode),
            useInverseTextNormalization = useInverseTextNormalization,
            vadThreshold = vadThreshold.takeIf { it in 0.05f..0.95f } ?: DEFAULT_VAD_THRESHOLD,
            vadMinSilenceSeconds = vadMinSilenceSeconds.takeIf { it in 0.3f..3f }
                ?: DEFAULT_VAD_MIN_SILENCE_SECONDS,
            modelId = modelId?.takeIf { it.isNotBlank() } ?: BundledModels.SENSE_VOICE.id,
            usePunctuation = usePunctuation,
            useAutoCorrection = useAutoCorrection,
            correctionRules = correctionRules?.let(TextNormalizer::parseRules).orEmpty(),
            punctuationMode = PunctuationMode.fromCode(punctuationModeCode),
            capitalization = CapitalizationMode.fromCode(capitalizationCode),
            provider = when (provider) {
                "qnn", "nnapi" -> provider
                else -> "cpu"
            },
            numThreads = numThreads.coerceIn(1, 4),
            debugModeEnabled = debugModeEnabled,
            debugSaveAudio = debugSaveAudio,
        )
    }
}

internal class AppSettings(context: Context) {
    private val preferences =
        (context.applicationContext ?: context).getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun loadUiTheme(): UiTheme = UiTheme.fromCode(preferences.getString(KEY_UI_THEME, UiTheme.SYSTEM.code))

    fun saveUiTheme(theme: UiTheme) {
        preferences.edit().putString(KEY_UI_THEME, theme.code).commit()
    }

    fun load(): AsrSettings = AsrSettings.fromStoredValues(
        languageCode = preferences.getString(KEY_LANGUAGE, RecognitionLanguage.AUTO.code),
        useInverseTextNormalization = preferences.getBoolean(KEY_USE_ITN, true),
        vadThreshold = preferences.getFloat(KEY_VAD_THRESHOLD, AsrSettings.DEFAULT_VAD_THRESHOLD),
        vadMinSilenceSeconds = preferences.getFloat(
            KEY_VAD_MIN_SILENCE_SECONDS,
            AsrSettings.DEFAULT_VAD_MIN_SILENCE_SECONDS,
        ),
        modelId = preferences.getString(KEY_MODEL_ID, BundledModels.SENSE_VOICE.id),
        usePunctuation = preferences.getBoolean(KEY_USE_PUNCTUATION, true),
        useAutoCorrection = preferences.getBoolean(KEY_USE_AUTO_CORRECTION, true),
        correctionRules = preferences.getString(KEY_CORRECTION_RULES, ""),
        punctuationModeCode = preferences.getString(KEY_PUNCTUATION_MODE, PunctuationMode.SMART.code),
        capitalizationCode = preferences.getString(KEY_CAPITALIZATION, CapitalizationMode.AS_SPOKEN.code),
        provider = preferences.getString(KEY_PROVIDER, "cpu"),
        numThreads = preferences.getInt(KEY_NUM_THREADS, 2),
        debugModeEnabled = preferences.getBoolean(KEY_DEBUG_MODE, false),
        debugSaveAudio = preferences.getBoolean(KEY_DEBUG_SAVE_AUDIO, true),
    )

    fun save(settings: AsrSettings) {
        preferences.edit()
            .putString(KEY_LANGUAGE, settings.language.code)
            .putBoolean(KEY_USE_ITN, settings.useInverseTextNormalization)
            .putFloat(KEY_VAD_THRESHOLD, settings.vadThreshold)
            .putFloat(KEY_VAD_MIN_SILENCE_SECONDS, settings.vadMinSilenceSeconds)
            .putString(KEY_MODEL_ID, settings.modelId)
            .putBoolean(KEY_USE_PUNCTUATION, settings.usePunctuation)
            .putBoolean(KEY_USE_AUTO_CORRECTION, settings.useAutoCorrection)
            .putString(KEY_CORRECTION_RULES, settings.correctionRules.joinToString("\n") {
                "${it.from}=>${it.to}"
            })
            .putString(KEY_PUNCTUATION_MODE, settings.punctuationMode.code)
            .putString(KEY_CAPITALIZATION, settings.capitalization.code)
            .putString(KEY_PROVIDER, settings.provider)
            .putInt(KEY_NUM_THREADS, settings.numThreads)
            .putBoolean(KEY_DEBUG_MODE, settings.debugModeEnabled)
            .putBoolean(KEY_DEBUG_SAVE_AUDIO, settings.debugSaveAudio)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "voice_settings"
        const val KEY_UI_THEME = "ui_theme"
        const val KEY_LANGUAGE = "recognition_language"
        const val KEY_USE_ITN = "use_inverse_text_normalization"
        const val KEY_VAD_THRESHOLD = "vad_threshold"
        const val KEY_VAD_MIN_SILENCE_SECONDS = "vad_min_silence_seconds"
        const val KEY_MODEL_ID = "selected_model_id"
        const val KEY_USE_PUNCTUATION = "use_punctuation"
        const val KEY_USE_AUTO_CORRECTION = "use_auto_correction"
        const val KEY_CORRECTION_RULES = "correction_rules"
        const val KEY_PUNCTUATION_MODE = "punctuation_mode"
        const val KEY_CAPITALIZATION = "capitalization"
        const val KEY_PROVIDER = "asr_provider"
        const val KEY_NUM_THREADS = "asr_num_threads"
        const val KEY_DEBUG_MODE = "debug_mode_enabled"
        const val KEY_DEBUG_SAVE_AUDIO = "debug_save_audio"
    }
}
