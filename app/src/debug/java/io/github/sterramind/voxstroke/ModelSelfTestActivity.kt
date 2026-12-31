package io.github.sterramind.voxstroke

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Debug-build-only offline model verification harness. Never packaged in release builds.
 * Usage: adb shell am start -n io.github.sterramind.voxstroke/.ModelSelfTestActivity \
 *   --es modelId <id> --es wav <abs-path-to-16bit-wav> [--es punct off|smart|auto] [--es provider cpu|qnn|nnapi]
 */
class ModelSelfTestActivity : Activity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply {
            textSize = 14f
            setTextColor(0xffffffff.toInt())
            setBackgroundColor(0xff111111.toInt())
            setPadding(24, 24, 24, 24)
            text = "Running model self-test…"
        }
        setContentView(ScrollView(this).apply { addView(output) })

        val modelId = intent.getStringExtra("modelId")
        val wavPath = intent.getStringExtra("wav") ?: ""
        val punctCode = intent.getStringExtra("punct") ?: "smart"
        val provider = intent.getStringExtra("provider") ?: "cpu"

        Thread {
            val report = try {
                val pcm = readPcm16Wav(File(wavPath))
                val manager = ModelManager(applicationContext)
                val definitionId = modelId ?: AppSettings(applicationContext).load().modelId
                val resolved = manager.resolve(definitionId)
                val settings = AppSettings(applicationContext).load().copy(
                    modelId = definitionId,
                    punctuationMode = PunctuationMode.fromCode(punctCode),
                    usePunctuation = punctCode != "off",
                    provider = provider,
                )
                val mode = settings.effectivePunctuationMode
                val punct = if (mode == PunctuationMode.AUTO || mode == PunctuationMode.SMART) {
                    val punctuationModel = manager.punctuationModel()
                    PunctuationProcessor(
                        punctuationModel.files.getValue("model"),
                        punctuationModel.assetRoot?.let { assets },
                    )
                } else null
                val engine = SherpaAsrEngine(
                    resolved,
                    settings,
                    punct,
                    applicationInfo.nativeLibraryDir,
                    assets,
                )
                engine.init()
                try {
                    val start = SystemClock.elapsedRealtime()
                    val segments = mutableListOf<String>()
                    pcm.asList().chunked(16000).forEach { chunk ->
                        segments += engine.acceptAudio(chunk.toShortArray())
                    }
                    segments += engine.finish()
                    val elapsed = SystemClock.elapsedRealtime() - start
                    val text = segments.joinToString("")
                    val decision = InferenceProvider.resolve(
                        provider,
                        resolved.definition.family,
                        resolved.files,
                        applicationInfo.nativeLibraryDir,
                    )
                    val engineEffective = runCatching {
                        engine.javaClass.getDeclaredField("lastEffectiveProvider")
                            .apply { isAccessible = true }
                            .get(engine) as? String
                    }.getOrNull() ?: decision.provider
                    "SELFTEST_OK model=$definitionId provider=$engineEffective requestedProvider=$provider " +
                        "fallback=${decision.usedFallback} punct=${settings.effectivePunctuationMode.code} " +
                        "pcmSamples=${pcm.size} elapsedMs=$elapsed segments=${segments.size}\n" +
                        "FALLBACK_REASON: ${decision.reason}\nTEXT: $text"
                } finally {
                    engine.release()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "MODEL_SELFTEST_FAILED", error)
                "SELFTEST_ERROR ${error.javaClass.simpleName}: ${error.message}\n${error.stackTraceToString().take(1500)}"
            }
            Log.i(TAG, report.replace('\n', ' '))
            runCatching {
                File(filesDir, "selftest_result.txt").writeText(report, Charsets.UTF_8)
            }
            runOnUiThread { output.text = report }
        }.start()
    }

    private fun readPcm16Wav(file: File): ShortArray = PcmWav.fromWav(file.readBytes())

    private companion object {
        const val TAG = "Voxstroke-SelfTest"
    }
}
