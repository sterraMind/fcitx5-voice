package io.github.sterramind.voxstroke

import android.content.Context
import android.content.res.Configuration
import android.media.MediaRecorder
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
    return android.view.ContextThemeWrapper(themedConfig, R.style.Theme_Voxstroke_Settings)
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

internal enum class AudioSourceMode(val code: String, val source: Int) {
    VOICE_RECOGNITION("voice_recognition", MediaRecorder.AudioSource.VOICE_RECOGNITION),
    VOICE_COMMUNICATION("voice_communication", MediaRecorder.AudioSource.VOICE_COMMUNICATION);

    companion object {
        fun fromCode(code: String?): AudioSourceMode =
            entries.firstOrNull { it.code == code } ?: VOICE_RECOGNITION
    }
}

internal enum class PunctuationMode(val code: String) {
    KEEP("keep"),
    AUTO("auto"),
    SMART("smart"),
    OFF("off");

    companion object {
        // Unknown or missing codes fall back to SMART: "off" lives only in the master switch now.
        fun fromCode(code: String?): PunctuationMode =
            entries.firstOrNull { it.code == code } ?: SMART
    }
}

/**
 * punctuation-single-source: older builds stored "off" inside punctuation_mode. The stored value
 * must never be "off" anymore — the master switch (use_punctuation) is the single on/off source.
 * Reading settings migrates a stored "off" into (switch off, smart) and persists it once.
 */
internal object PunctuationSettingsMigration {
    fun migrate(usePunctuation: Boolean, punctuationModeCode: String?): Pair<Boolean, String> =
        if (punctuationModeCode == PunctuationMode.OFF.code) {
            false to PunctuationMode.SMART.code
        } else {
            usePunctuation to (punctuationModeCode ?: PunctuationMode.SMART.code)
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

/**
 * 模型驻留策略（openspec model-residency-setting 决策 1）。
 * 持久化值与 fork（kamjin3086/andriod-voice-ime）的 ModelResidency 对齐；
 * resident 为默认档，不主动释放引擎。idleMillis 是面板空闲多久后允许释放引擎。
 */
internal enum class ModelResidency(val code: String, val idleMillis: Long?) {
    RESIDENT("resident", null),
    IMMEDIATE("immediate", 0L),
    FIVE_MINUTES("5m", 300_000L),
    THIRTY_MINUTES("30m", 1_800_000L);

    companion object {
        val DEFAULT = RESIDENT

        fun fromCode(code: String?): ModelResidency =
            entries.firstOrNull { it.code == code } ?: DEFAULT
    }
}

internal data class LlmSettings(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
) {
    companion object {
        const val DEFAULT_PROMPT =
            "你是语音识别后处理助手。请修正错别字、同音字、语法和标点，保持原意，只输出修正后的文本，不要解释。"
    }
}

/** 监听地址模式（openspec asr-server-bind-address）。 */
internal enum class AsrServerBindMode(val code: String) {
    AUTO("auto"),
    ALL("all"),
    CUSTOM("custom");

    companion object {
        fun fromCode(code: String?): AsrServerBindMode =
            entries.firstOrNull { it.code == code } ?: AUTO
    }
}

/**
 * 本地 ASR HTTP 服务设置（openspec phone-asr-http-server）。
 * 默认关闭：只有用户主动打开开关后 [AsrServerService] 才会监听端口。
 */
internal data class AsrServerSettings(
    val enabled: Boolean = false,
    val port: Int = DEFAULT_PORT,
    /** 首次开启时生成，之后保持不变；设置页可查看与复制。 */
    val token: String = "",
    /** 监听地址模式：自动（Tailscale 优先）、所有接口或指定地址。 */
    val bindMode: AsrServerBindMode = AsrServerBindMode.AUTO,
    /** [AsrServerBindMode.CUSTOM] 时生效：用户指定的本机 IPv4 地址。 */
    val bindHost: String = "",
) {
    companion object {
        const val DEFAULT_PORT = 8765
    }
}

/**
 * 远程语音服务设置（openspec remote-asr-service）。
 * 默认关闭：开启后输入法不加载本地模型、不做本地推理，录音音频发往用户填写的云端接口。
 */
internal data class RemoteAsrSettings(
    val enabled: Boolean = false,
    /** 服务地址 base URL，例如 http://100.64.0.8:8765；实际请求发到 {base}/v1/audio/transcriptions。 */
    val baseUrl: String = "",
    /** 可选访问令牌；非空时请求附 Authorization: Bearer <token>。 */
    val token: String = "",
)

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
    val sentenceEndPeriod: Boolean = false,
    val capitalization: CapitalizationMode = CapitalizationMode.AS_SPOKEN,
    val provider: String = "cpu",
    val numThreads: Int = 2,
    val audioSource: AudioSourceMode = AudioSourceMode.VOICE_RECOGNITION,
    val echoCancellation: Boolean = true,
    val debugModeEnabled: Boolean = false,
    val debugSaveAudio: Boolean = true,
) {
    val effectivePunctuationMode: PunctuationMode
        get() = if (!usePunctuation) PunctuationMode.OFF else punctuationMode

    companion object {
        const val DEFAULT_VAD_THRESHOLD = 0.25f
        const val DEFAULT_VAD_MIN_SILENCE_SECONDS = 0.5f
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
            memoryLexicon: String? = "",
            punctuationModeCode: String? = PunctuationMode.SMART.code,
            sentenceEndPeriod: Boolean = false,
            capitalizationCode: String? = CapitalizationMode.AS_SPOKEN.code,
            provider: String? = "cpu",
            numThreads: Int = 2,
            audioSourceCode: String? = AudioSourceMode.VOICE_RECOGNITION.code,
            echoCancellation: Boolean = true,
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
            // Legacy "memory lexicon" entries are merged into the single replacement-rule list.
            correctionRules = (
                correctionRules?.let(TextNormalizer::parseRules).orEmpty() +
                    memoryLexicon?.let(TextNormalizer::parseRules).orEmpty()
                ).distinct(),
            punctuationMode = PunctuationMode.fromCode(punctuationModeCode),
            sentenceEndPeriod = sentenceEndPeriod,
            capitalization = CapitalizationMode.fromCode(capitalizationCode),
            provider = when (provider) {
                "qnn", "nnapi" -> provider
                else -> "cpu"
            },
            numThreads = numThreads.coerceIn(1, 4),
            audioSource = AudioSourceMode.fromCode(audioSourceCode),
            echoCancellation = echoCancellation,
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

    fun loadModelResidency(): ModelResidency =
        ModelResidency.fromCode(preferences.getString(KEY_MODEL_RESIDENCY, ModelResidency.DEFAULT.code))

    fun saveModelResidency(residency: ModelResidency) {
        preferences.edit().putString(KEY_MODEL_RESIDENCY, residency.code).apply()
    }

    fun load(): AsrSettings {
        val storedUsePunctuation = preferences.getBoolean(KEY_USE_PUNCTUATION, true)
        val storedPunctuationModeCode =
            preferences.getString(KEY_PUNCTUATION_MODE, PunctuationMode.SMART.code)
        val (usePunctuation, punctuationModeCode) =
            PunctuationSettingsMigration.migrate(storedUsePunctuation, storedPunctuationModeCode)
        if (storedPunctuationModeCode == PunctuationMode.OFF.code) {
            // Persist the migrated pair once; later loads take the normal path (no stored "off").
            preferences.edit()
                .putBoolean(KEY_USE_PUNCTUATION, usePunctuation)
                .putString(KEY_PUNCTUATION_MODE, punctuationModeCode)
                .commit()
        }
        return AsrSettings.fromStoredValues(
            languageCode = preferences.getString(KEY_LANGUAGE, RecognitionLanguage.AUTO.code),
            useInverseTextNormalization = preferences.getBoolean(KEY_USE_ITN, true),
            vadThreshold = preferences.getFloat(KEY_VAD_THRESHOLD, AsrSettings.DEFAULT_VAD_THRESHOLD),
            vadMinSilenceSeconds = preferences.getFloat(
                KEY_VAD_MIN_SILENCE_SECONDS,
                AsrSettings.DEFAULT_VAD_MIN_SILENCE_SECONDS,
            ),
            modelId = preferences.getString(KEY_MODEL_ID, BundledModels.SENSE_VOICE.id),
            usePunctuation = usePunctuation,
            useAutoCorrection = preferences.getBoolean(KEY_USE_AUTO_CORRECTION, true),
            correctionRules = preferences.getString(KEY_CORRECTION_RULES, ""),
            memoryLexicon = preferences.getString(KEY_MEMORY_LEXICON, ""),
            punctuationModeCode = punctuationModeCode,
            sentenceEndPeriod = preferences.getBoolean(KEY_SENTENCE_END_PERIOD, false),
            capitalizationCode = preferences.getString(KEY_CAPITALIZATION, CapitalizationMode.AS_SPOKEN.code),
            provider = preferences.getString(KEY_PROVIDER, "cpu"),
            numThreads = preferences.getInt(KEY_NUM_THREADS, 2),
            audioSourceCode = preferences.getString(KEY_AUDIO_SOURCE, AudioSourceMode.VOICE_RECOGNITION.code),
            echoCancellation = preferences.getBoolean(KEY_ECHO_CANCELLATION, true),
            debugModeEnabled = preferences.getBoolean(KEY_DEBUG_MODE, false),
            debugSaveAudio = preferences.getBoolean(KEY_DEBUG_SAVE_AUDIO, true),
        )
    }

    fun loadLlmSettings(): LlmSettings = LlmSettings(
        enabled = preferences.getBoolean(KEY_LLM_ENABLED, false),
        baseUrl = preferences.getString(KEY_LLM_BASE_URL, "").orEmpty(),
        apiKey = preferences.getString(KEY_LLM_API_KEY, "").orEmpty(),
        model = preferences.getString(KEY_LLM_MODEL, "").orEmpty(),
    )

    fun saveLlmSettings(settings: LlmSettings) {
        preferences.edit()
            .putBoolean(KEY_LLM_ENABLED, settings.enabled)
            .putString(KEY_LLM_BASE_URL, settings.baseUrl)
            .putString(KEY_LLM_API_KEY, settings.apiKey)
            .putString(KEY_LLM_MODEL, settings.model)
            .apply()
    }

    fun loadRemoteAsrSettings(): RemoteAsrSettings = RemoteAsrSettings(
        enabled = preferences.getBoolean(KEY_REMOTE_ASR_ENABLED, false),
        baseUrl = preferences.getString(KEY_REMOTE_ASR_BASE_URL, "").orEmpty().trim(),
        token = preferences.getString(KEY_REMOTE_ASR_TOKEN, "").orEmpty(),
    )

    fun saveRemoteAsrSettings(settings: RemoteAsrSettings) {
        preferences.edit()
            .putBoolean(KEY_REMOTE_ASR_ENABLED, settings.enabled)
            .putString(KEY_REMOTE_ASR_BASE_URL, settings.baseUrl.trim())
            .putString(KEY_REMOTE_ASR_TOKEN, settings.token)
            .apply()
    }

    fun loadAsrServerSettings(): AsrServerSettings = AsrServerSettings(
        enabled = preferences.getBoolean(KEY_ASR_SERVER_ENABLED, false),
        port = preferences.getInt(KEY_ASR_SERVER_PORT, AsrServerSettings.DEFAULT_PORT),
        token = preferences.getString(KEY_ASR_SERVER_TOKEN, "").orEmpty(),
        bindMode = AsrServerBindMode.fromCode(preferences.getString(KEY_ASR_SERVER_BIND_MODE, null)),
        bindHost = preferences.getString(KEY_ASR_SERVER_BIND_HOST, "").orEmpty().trim(),
    )

    fun saveAsrServerSettings(settings: AsrServerSettings) {
        preferences.edit()
            .putBoolean(KEY_ASR_SERVER_ENABLED, settings.enabled)
            .putInt(KEY_ASR_SERVER_PORT, settings.port)
            .putString(KEY_ASR_SERVER_TOKEN, settings.token)
            .putString(KEY_ASR_SERVER_BIND_MODE, settings.bindMode.code)
            .putString(KEY_ASR_SERVER_BIND_HOST, settings.bindHost.trim())
            .apply()
    }

    /** 模型市场目录地址；空字符串表示使用内置默认地址。不影响识别器构建，不进 ASR_PREF_KEYS。 */
    fun loadMarketCatalogUrl(): String = preferences.getString(KEY_MARKET_CATALOG_URL, "").orEmpty().trim()

    fun saveMarketCatalogUrl(url: String) {
        preferences.edit().putString(KEY_MARKET_CATALOG_URL, url.trim()).apply()
    }

    /**
     * 读取服务 token；没有时生成一个 32 字节随机值并保存。
     * 用 commit 而不是 apply：紧接着服务就要用这个值校验请求。
     */
    fun loadOrCreateAsrServerToken(): String {
        val stored = preferences.getString(KEY_ASR_SERVER_TOKEN, "").orEmpty()
        if (stored.isNotEmpty()) return stored
        return regenerateAsrServerToken()
    }

    /**
     * 生成并保存一个新的 token，返回新值。设置页的「重新生成」按钮调用它；
     * 用 commit 而不是 apply，保证服务重启前新值已经落盘。
     */
    fun regenerateAsrServerToken(): String {
        val generated = generateAsrServerToken()
        preferences.edit().putString(KEY_ASR_SERVER_TOKEN, generated).commit()
        return generated
    }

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
            // Legacy key cleared: entries are migrated into correction_rules on load.
            .putString(KEY_MEMORY_LEXICON, "")
            .putString(KEY_PUNCTUATION_MODE, settings.punctuationMode.code)
            .putBoolean(KEY_SENTENCE_END_PERIOD, settings.sentenceEndPeriod)
            .putString(KEY_CAPITALIZATION, settings.capitalization.code)
            .putString(KEY_PROVIDER, settings.provider)
            .putInt(KEY_NUM_THREADS, settings.numThreads)
            .putString(KEY_AUDIO_SOURCE, settings.audioSource.code)
            .putBoolean(KEY_ECHO_CANCELLATION, settings.echoCancellation)
            .putBoolean(KEY_DEBUG_MODE, settings.debugModeEnabled)
            .putBoolean(KEY_DEBUG_SAVE_AUDIO, settings.debugSaveAudio)
            .apply()
    }

    companion object {
        const val PREFERENCES_NAME = "voice_settings"
        const val KEY_UI_THEME = "ui_theme"
        const val KEY_MODEL_RESIDENCY = "model_residency"
        const val KEY_LANGUAGE = "recognition_language"
        const val KEY_USE_ITN = "use_inverse_text_normalization"
        const val KEY_VAD_THRESHOLD = "vad_threshold"
        const val KEY_VAD_MIN_SILENCE_SECONDS = "vad_min_silence_seconds"
        const val KEY_MODEL_ID = "selected_model_id"
        const val KEY_USE_PUNCTUATION = "use_punctuation"
        const val KEY_USE_AUTO_CORRECTION = "use_auto_correction"
        const val KEY_CORRECTION_RULES = "correction_rules"
        const val KEY_MEMORY_LEXICON = "memory_lexicon"
        const val KEY_PUNCTUATION_MODE = "punctuation_mode"
        const val KEY_SENTENCE_END_PERIOD = "sentence_end_period"
        const val KEY_CAPITALIZATION = "capitalization"
        const val KEY_PROVIDER = "asr_provider"
        const val KEY_NUM_THREADS = "asr_num_threads"
        const val KEY_AUDIO_SOURCE = "audio_source"
        const val KEY_ECHO_CANCELLATION = "echo_cancellation"
        const val KEY_DEBUG_MODE = "debug_mode_enabled"
        const val KEY_DEBUG_SAVE_AUDIO = "debug_save_audio"
        const val KEY_LLM_ENABLED = "llm_enabled"
        const val KEY_LLM_BASE_URL = "llm_base_url"
        const val KEY_LLM_API_KEY = "llm_api_key"
        const val KEY_LLM_MODEL = "llm_model"
        const val KEY_ASR_SERVER_ENABLED = "asr_server_enabled"
        const val KEY_ASR_SERVER_PORT = "asr_server_port"
        const val KEY_ASR_SERVER_TOKEN = "asr_server_token"
        const val KEY_ASR_SERVER_BIND_MODE = "asr_server_bind_mode"
        const val KEY_ASR_SERVER_BIND_HOST = "asr_server_bind_host"
        const val KEY_REMOTE_ASR_ENABLED = "remote_asr_enabled"
        const val KEY_REMOTE_ASR_BASE_URL = "remote_asr_base_url"
        const val KEY_REMOTE_ASR_TOKEN = "remote_asr_token"

        /** 模型市场目录地址覆盖；空值表示使用 ModelMarketCatalog.DEFAULT_CATALOG_URL。 */
        const val KEY_MARKET_CATALOG_URL = "market_catalog_url"

        /**
         * 影响识别器构建的偏好键（load() 读取的全部键）。
         * 输入法服务监听这些键的变更并触发后台预热；新增识别相关键时必须同步维护本集合。
         */
        val ASR_PREF_KEYS: Set<String> = setOf(
            KEY_LANGUAGE,
            KEY_USE_ITN,
            KEY_VAD_THRESHOLD,
            KEY_VAD_MIN_SILENCE_SECONDS,
            KEY_MODEL_ID,
            KEY_USE_PUNCTUATION,
            KEY_USE_AUTO_CORRECTION,
            KEY_CORRECTION_RULES,
            KEY_MEMORY_LEXICON,
            KEY_PUNCTUATION_MODE,
            KEY_SENTENCE_END_PERIOD,
            KEY_CAPITALIZATION,
            KEY_PROVIDER,
            KEY_NUM_THREADS,
            KEY_AUDIO_SOURCE,
            KEY_ECHO_CANCELLATION,
            KEY_DEBUG_MODE,
            KEY_DEBUG_SAVE_AUDIO,
        )
    }
}
