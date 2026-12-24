package org.fcitx.fcitx5.android.voice

import android.util.Log
import com.k2fsa.sherpa.onnx.OfflinePunctuation
import com.k2fsa.sherpa.onnx.OfflinePunctuationConfig
import com.k2fsa.sherpa.onnx.OfflinePunctuationModelConfig

internal open class PunctuationProcessor(
    private val modelPath: String,
) {
    private var punctuation: OfflinePunctuation? = null

    @Synchronized
    open fun init() {
        if (punctuation != null) return
        Log.i(TAG, "PUNCTUATION_INIT_START")
        // sherpa-onnx requires assetManager=null when using absolute filesystem paths
        punctuation = OfflinePunctuation(
            assetManager = null,
            config = OfflinePunctuationConfig(
                model = OfflinePunctuationModelConfig(
                    ctTransformer = modelPath,
                    numThreads = 1,
                    debug = false,
                    provider = "cpu",
                ),
            ),
        )
        Log.i(TAG, "PUNCTUATION_INIT_SUCCESS")
    }

    @Synchronized
    open fun addPunctuation(text: String): String {
        val active = punctuation ?: run {
            init()
            checkNotNull(punctuation) { "Punctuation model is not initialized" }
        }
        if (text.isBlank()) return text
        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        val result = active.addPunctuation(text)
        Log.i(
            TAG,
            "PUNCTUATION_SUCCESS elapsedMs=${android.os.SystemClock.elapsedRealtime() - startedAtMs} " +
                    "inputLength=${text.length} outputLength=${result.length}",
        )
        return result
    }

    @Synchronized
    fun release() {
        punctuation?.release()
        punctuation = null
    }

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
    }
}
