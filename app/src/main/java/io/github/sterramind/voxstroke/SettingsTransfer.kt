package io.github.sterramind.voxstroke

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

internal data class ExportedSettings(
    val asr: AsrSettings,
    val uiTheme: UiTheme,
    val uiLanguage: UiLanguage,
    val llm: LlmSettings,
    val remote: RemoteAsrSettings,
)

/** JSON export/import of every user-configurable setting. No audio or debug recordings are included. */
internal object SettingsTransfer {
    const val FORMAT_VERSION = 1

    fun exportToJson(
        asr: AsrSettings,
        uiTheme: UiTheme,
        uiLanguage: UiLanguage,
        llm: LlmSettings,
        remote: RemoteAsrSettings = RemoteAsrSettings(),
    ): String = Json.stringify(
        jsonObject(
            "formatVersion" to FORMAT_VERSION,
            "asr" to jsonObject(
                "language" to asr.language.code,
                "useInverseTextNormalization" to asr.useInverseTextNormalization,
                "vadThreshold" to asr.vadThreshold,
                "vadMinSilenceSeconds" to asr.vadMinSilenceSeconds,
                "modelId" to asr.modelId,
                "usePunctuation" to asr.usePunctuation,
                "useAutoCorrection" to asr.useAutoCorrection,
                "punctuationMode" to asr.punctuationMode.code,
                "sentenceEndPeriod" to asr.sentenceEndPeriod,
                "capitalization" to asr.capitalization.code,
                "provider" to asr.provider,
                "numThreads" to asr.numThreads,
                "audioSource" to asr.audioSource.code,
                "echoCancellation" to asr.echoCancellation,
                "debugModeEnabled" to asr.debugModeEnabled,
                "debugSaveAudio" to asr.debugSaveAudio,
                "correctionRules" to asr.correctionRules.map {
                    jsonObject("from" to it.from, "to" to it.to)
                },
            ),
            "uiTheme" to uiTheme.code,
            "uiLanguage" to uiLanguage.code,
            "llm" to jsonObject(
                "enabled" to llm.enabled,
                "baseUrl" to llm.baseUrl,
                "apiKey" to llm.apiKey,
                "model" to llm.model,
            ),
            "remote" to jsonObject(
                "enabled" to remote.enabled,
                "baseUrl" to remote.baseUrl,
                "token" to remote.token,
            ),
        )
    )

    fun parse(json: String): ExportedSettings {
        val root = Json.parse(json) as? Map<*, *> ?: throw IllegalArgumentException("Settings file is not a JSON object")
        val asrMap = root["asr"] as? Map<*, *> ?: throw IllegalArgumentException("Missing 'asr' section")
        val rules = (asrMap["correctionRules"] as? List<*>).orEmpty().mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val from = (map["from"] as? String).orEmpty()
            val to = (map["to"] as? String).orEmpty()
            if (from.isBlank()) null else CorrectionRule(from, to)
        }
        val asr = AsrSettings.fromStoredValues(
            languageCode = asrMap["language"] as? String,
            useInverseTextNormalization = asrMap["useInverseTextNormalization"] as? Boolean ?: true,
            vadThreshold = (asrMap["vadThreshold"] as? Number)?.toFloat() ?: AsrSettings.DEFAULT_VAD_THRESHOLD,
            vadMinSilenceSeconds = (asrMap["vadMinSilenceSeconds"] as? Number)?.toFloat()
                ?: AsrSettings.DEFAULT_VAD_MIN_SILENCE_SECONDS,
            modelId = asrMap["modelId"] as? String,
            usePunctuation = asrMap["usePunctuation"] as? Boolean ?: true,
            useAutoCorrection = asrMap["useAutoCorrection"] as? Boolean ?: true,
            correctionRules = "",
            punctuationModeCode = asrMap["punctuationMode"] as? String,
            sentenceEndPeriod = asrMap["sentenceEndPeriod"] as? Boolean ?: false,
            capitalizationCode = asrMap["capitalization"] as? String,
            provider = asrMap["provider"] as? String,
            numThreads = (asrMap["numThreads"] as? Number)?.toInt() ?: 2,
            audioSourceCode = asrMap["audioSource"] as? String,
            echoCancellation = asrMap["echoCancellation"] as? Boolean ?: true,
            debugModeEnabled = asrMap["debugModeEnabled"] as? Boolean ?: false,
            debugSaveAudio = asrMap["debugSaveAudio"] as? Boolean ?: true,
        ).copy(correctionRules = rules.distinct())
        val llmMap = root["llm"] as? Map<*, *>
        val llm = LlmSettings(
            enabled = llmMap?.get("enabled") as? Boolean ?: false,
            baseUrl = llmMap?.get("baseUrl") as? String ?: "",
            apiKey = llmMap?.get("apiKey") as? String ?: "",
            model = llmMap?.get("model") as? String ?: "",
        )
        val remoteMap = root["remote"] as? Map<*, *>
        val remote = RemoteAsrSettings(
            enabled = remoteMap?.get("enabled") as? Boolean ?: false,
            baseUrl = remoteMap?.get("baseUrl") as? String ?: "",
            token = remoteMap?.get("token") as? String ?: "",
        )
        return ExportedSettings(
            asr = asr,
            uiTheme = UiTheme.fromCode(root["uiTheme"] as? String),
            uiLanguage = UiLanguage.fromCode(root["uiLanguage"] as? String),
            llm = llm,
            remote = remote,
        )
    }

    /** Persists the imported settings. Call on the main thread (AppCompat may recreate activities). */
    fun apply(context: Context, exported: ExportedSettings) {
        val store = AppSettings(context)
        store.save(exported.asr)
        store.saveLlmSettings(exported.llm)
        store.saveRemoteAsrSettings(exported.remote)
        if (exported.uiTheme != store.loadUiTheme()) {
            store.saveUiTheme(exported.uiTheme)
            AppCompatDelegate.setDefaultNightMode(exported.uiTheme.appCompatMode)
        }
        if (exported.uiLanguage != currentUiLanguage(context)) {
            AppCompatDelegate.setApplicationLocales(exported.uiLanguage.toLocaleList())
        }
    }
}
