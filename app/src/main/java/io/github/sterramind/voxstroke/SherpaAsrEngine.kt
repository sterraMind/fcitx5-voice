package io.github.sterramind.voxstroke

import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineFunAsrNanoModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.QnnConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

internal class SherpaAsrEngine(
    private val model: ResolvedModel,
    private val settings: AsrSettings,
    punctuation: PunctuationProcessor? = null,
    private val nativeLibraryDir: String? = null,
    private val assetManager: android.content.res.AssetManager? = null,
) : AsrEngine {
    private val audio = AudioBuffer(FALLBACK_BUFFER_SAMPLES)
    private val postProcessor = TextPostProcessor(punctuation, settings)
    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private var segmenter: SileroVadSegmenter? = null
    private var vadSegmentCount = 0
    private var activeQnnPlan: InferenceProvider.QnnPlan? = null
    var lastEffectiveProvider: String = PROVIDER_CPU
        private set
    var lastProviderFallbackReason: String = ""
        private set

    /** True when the model files are assets-relative and sherpa-onnx should read them via [assetManager]. */
    private val useAssetManager: Boolean
        get() = assetManager != null && model.assetRoot != null

    @Synchronized
    override fun init() {
        if (recognizer != null) return
        Log.i(TAG, "MODEL_INIT_START id=${model.definition.id} family=${model.definition.family}")
        val vadPath = model.files["vad"] ?: error("Model ${model.definition.id} has no VAD file")
        val vadConfig = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadPath,
                threshold = settings.vadThreshold,
                minSilenceDuration = settings.vadMinSilenceSeconds,
                minSpeechDuration = VAD_MIN_SPEECH_SECONDS,
                windowSize = VAD_WINDOW_SAMPLES,
                maxSpeechDuration = VAD_MAX_SPEECH_SECONDS,
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
            provider = "cpu",
        )
        val manager = assetManager
        val newVad = if (useAssetManager && manager != null) {
            Vad(manager, vadConfig)
        } else {
            Vad(config = vadConfig)
        }
        val provider = resolveProvider()
        try {
            newVad.acceptWaveform(FloatArray(VAD_WINDOW_SAMPLES))
            newVad.reset()
            recognizer = createRecognizer(provider)
            vad = newVad
            segmenter = createSegmenter(newVad)
            postProcessor.init()
        } catch (error: Throwable) {
            newVad.release()
            postProcessor.release()
            throw error
        }
        Log.i(
            TAG,
            "MODEL_INIT_SUCCESS id=${model.definition.id} language=${settings.language.code} " +
                    "itn=${settings.useInverseTextNormalization} " +
                    "punctuation=${settings.usePunctuation} provider=$provider effectiveProvider=$lastEffectiveProvider " +
                    "vadThreshold=${settings.vadThreshold} endpointSilence=${settings.vadMinSilenceSeconds}",
        )
    }

    private fun buildModelConfig(files: Map<String, String>, provider: String): OfflineModelConfig =
        when (model.definition.family) {
            ModelFamily.SENSE_VOICE -> {
                val senseVoice = OfflineSenseVoiceModelConfig(
                    model = files.getValue("model"),
                    language = settings.language.code,
                    useInverseTextNormalization = settings.useInverseTextNormalization,
                )
                if (provider == PROVIDER_QNN) {
                    senseVoice.qnnConfig = buildQnnConfig() ?: QnnConfig()
                }
                OfflineModelConfig(
                    senseVoice = senseVoice,
                    tokens = files.getValue("tokens"),
                    numThreads = engineThreads(),
                    provider = provider,
                )
            }

            ModelFamily.PARAFORMER -> {
                val paraformer = OfflineParaformerModelConfig(model = files.getValue("model"))
                if (provider == PROVIDER_QNN) {
                    paraformer.qnnConfig = buildQnnConfig() ?: QnnConfig()
                }
                OfflineModelConfig(
                    paraformer = paraformer,
                    tokens = files.getValue("tokens"),
                    numThreads = engineThreads(),
                    provider = provider,
                )
            }

            ModelFamily.WHISPER -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = files.getValue("encoder"),
                    decoder = files.getValue("decoder"),
                    language = whisperLanguage(),
                    task = "transcribe",
                    tailPaddings = 0,
                    enableTokenTimestamps = false,
                    enableSegmentTimestamps = false,
                ),
                tokens = files.getValue("tokens"),
                numThreads = engineThreads(),
                provider = provider,
            )

            ModelFamily.FUNASR_NANO -> OfflineModelConfig(
                funasrNano = OfflineFunAsrNanoModelConfig(
                    encoderAdaptor = files.getValue("encoderAdaptor"),
                    llm = files.getValue("llm"),
                    embedding = files.getValue("embedding"),
                    tokenizer = tokenizerDirectory(files.getValue("tokenizer")),
                    systemPrompt = "You are a helpful assistant.",
                    userPrompt = "语音转写：",
                    maxNewTokens = 512,
                    temperature = 1e-6f,
                    topP = 0.8f,
                    seed = 42,
                    language = funAsrNanoLanguage(),
                    itn = settings.useInverseTextNormalization,
                    hotwords = "",
                ),
                tokens = "",
                numThreads = engineThreads(),
                provider = provider,
            )

            ModelFamily.QWEN3_ASR -> OfflineModelConfig(
                qwen3Asr = OfflineQwen3AsrModelConfig(
                    convFrontend = files.getValue("convFrontend"),
                    encoder = files.getValue("encoder"),
                    decoder = files.getValue("decoder"),
                    tokenizer = tokenizerDirectory(files.getValue("tokenizer")),
                    maxTotalLen = 512,
                    maxNewTokens = 128,
                    temperature = 0f,
                    topP = 1f,
                    seed = 0,
                    hotwords = "",
                ),
                tokens = "",
                numThreads = engineThreads(),
                provider = provider,
            )

            null -> error("Model ${model.definition.id} has no family")
        }

    /**
     * sherpa-onnx infers the language from the audio for multilingual whisper models
     * when the value is left empty, so AUTO maps to "" instead of "auto" (which is
     * not a valid whisper language token).
     */
    private fun whisperLanguage(): String = when (settings.language) {
        RecognitionLanguage.AUTO -> ""
        RecognitionLanguage.MANDARIN -> "zh"
        RecognitionLanguage.CANTONESE -> "yue"
        RecognitionLanguage.ENGLISH -> "en"
        RecognitionLanguage.JAPANESE -> "ja"
        RecognitionLanguage.KOREAN -> "ko"
    }

    /** FunASR-Nano detects the language itself when the value is left empty. */
    private fun funAsrNanoLanguage(): String =
        if (settings.language == RecognitionLanguage.AUTO) "" else settings.language.code

    /**
     * FunASR-Nano and Qwen3-ASR load their tokenizer from a directory (validated against
     * vocab.json/merges.txt/tokenizer.json inside it), while the catalog may point at a
     * file such as tokenizer.json or tokens.txt, so resolve to the containing directory.
     * Asset-mode paths are relative to the APK assets root, so the directory is derived by
     * string slicing instead of java.io.File.
     */
    private fun tokenizerDirectory(path: String): String {
        if (useAssetManager) {
            val separator = path.lastIndexOf('/')
            return if (separator > 0) path.substring(0, separator) else path
        }
        val file = File(path)
        return if (file.isDirectory) file.absolutePath else file.parentFile?.absolutePath ?: path
    }

    private fun engineThreads(): Int = settings.numThreads.coerceIn(1, 4)

    /**
     * Delegates provider safety to [InferenceProvider]: QNN is only used when a verified
     * context binary AND QNN shared libraries exist on disk (sherpa-onnx calls _Exit(-1)
     * natively when QNN libraries or context binaries are missing or incompatible, which
     * no JVM try/catch can intercept). Everything else falls back to CPU with a logged reason.
     */
    private fun resolveProvider(): String {
        val decision = InferenceProvider.resolve(
            requestedProvider = settings.provider,
            family = model.definition.family,
            files = model.files,
            nativeLibraryDir = nativeLibraryDir,
        )
        lastProviderFallbackReason = decision.reason
        activeQnnPlan = decision.qnn
        if (decision.usedFallback) {
            Log.w(
                TAG,
                "MODEL_PROVIDER_FALLBACK id=${model.definition.id} requested=${decision.requestedProvider} " +
                        "effective=${decision.provider} reason=${decision.reason}",
            )
        } else {
            Log.i(
                TAG,
                "MODEL_PROVIDER_DECISION id=${model.definition.id} requested=${decision.requestedProvider} effective=${decision.provider}",
            )
        }
        return decision.provider
    }

    /**
     * Recreates the recognizer on pure CPU when a QNN/NNAPI init throws, so devices
     * without a usable NPU delegate still get working recognition.
     */
    private fun createRecognizer(provider: String): OfflineRecognizer = try {
        val created = newRecognizer(provider)
        lastEffectiveProvider = provider
        created
    } catch (error: Throwable) {
        if (provider == PROVIDER_CPU) throw error
        val reason = "${error.javaClass.simpleName}: ${error.message}"
        lastProviderFallbackReason = reason
        lastEffectiveProvider = PROVIDER_CPU
        Log.w(TAG, "MODEL_PROVIDER_FALLBACK id=${model.definition.id} requested=$provider effective=cpu reason=$reason")
        newRecognizer(PROVIDER_CPU)
    }

    private fun newRecognizer(provider: String): OfflineRecognizer {
        val config = OfflineRecognizerConfig(
            modelConfig = buildModelConfig(model.files, provider),
            decodingMethod = "greedy_search",
        )
        val manager = assetManager
        return if (useAssetManager && manager != null) {
            OfflineRecognizer(manager, config)
        } else {
            OfflineRecognizer(config = config)
        }
    }

    private fun buildQnnConfig(): QnnConfig? = activeQnnPlan?.let { plan ->
        QnnConfig(
            backendLib = plan.backendLib,
            contextBinary = plan.contextBinary,
            systemLib = plan.systemLib,
        )
    }

    @Synchronized
    override fun reset() {
        audio.reset()
        vadSegmentCount = 0
        vad?.reset()
        segmenter?.reset()
    }

    @Synchronized
    override fun acceptAudio(samples: ShortArray): List<String> {
        audio.append(samples)
        return decodeSegments(checkNotNull(segmenter) { "Silero VAD segmenter is not initialized" }.accept(samples))
    }

    @Synchronized
    override fun finish(): List<String> {
        val activeVad = checkNotNull(vad) { "Silero VAD is not initialized" }
        val activeSegmenter = checkNotNull(segmenter) { "Silero VAD segmenter is not initialized" }
        return try {
            val results = decodeSegments(activeSegmenter.flush())
            val samples = audio.take()
            val stats = activeSegmenter.stats()
            Log.i(
                TAG,
                "VAD_STATS frames=${stats.frameCount} speechFrames=${stats.speechFrameCount} " +
                        "maxProbability=${stats.maxProbability}",
            )
            if (shouldDecodeFullRecording(vadSegmentCount, samples.size, stats.speechFrameCount)) {
                Log.w(TAG, "VAD_FALLBACK samples=${samples.size} speechFrames=${stats.speechFrameCount}")
                decode(samples.toNormalizedFloatArray())?.let(::listOf).orEmpty()
            } else {
                if (vadSegmentCount == 0 && samples.isNotEmpty()) {
                    Log.i(
                        TAG,
                        "VAD_SILENT samples=${samples.size} speechFrames=${stats.speechFrameCount} " +
                                "maxProbability=${stats.maxProbability}",
                    )
                }
                results
            }
        } finally {
            audio.reset()
            vadSegmentCount = 0
            activeVad.reset()
            activeSegmenter.reset()
        }
    }

    private fun decodeSegments(segments: List<ShortArray>): List<String> = buildList {
        segments.forEach { samples ->
            vadSegmentCount++
            Log.i(TAG, "VAD_SEGMENT samples=${samples.size}")
            decode(samples.toNormalizedFloatArray())?.let(::add)
        }
    }

    private fun createSegmenter(activeVad: Vad): SileroVadSegmenter =
        SileroVadSegmenter(
            sampleRate = SAMPLE_RATE,
            frameSize = VAD_WINDOW_SAMPLES,
            threshold = settings.vadThreshold,
            minSpeechSeconds = VAD_MIN_SPEECH_SECONDS,
            minSilenceSeconds = settings.vadMinSilenceSeconds,
            preRollSeconds = VAD_PRE_ROLL_SECONDS,
            maxSpeechSeconds = VAD_MAX_SPEECH_SECONDS,
            probability = activeVad::compute,
        )

    private fun decode(samples: FloatArray): String? {
        val activeRecognizer = checkNotNull(recognizer) { "OfflineRecognizer is not initialized" }
        val startedAtMs = SystemClock.elapsedRealtime()
        Log.i(TAG, "ASR_START samples=${samples.size} sampleRate=$SAMPLE_RATE")
        val stream = activeRecognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            activeRecognizer.decode(stream)
            val result = activeRecognizer.getResult(stream)
            val text = applyPostProcessing(result.text.cleanTranscript())
            val elapsedMs = SystemClock.elapsedRealtime() - startedAtMs
            if (text.isEmpty()) {
                Log.i(TAG, "ASR_EMPTY samples=${samples.size} elapsedMs=$elapsedMs")
            } else {
                Log.i(
                    TAG,
                    "ASR_SUCCESS samples=${samples.size} elapsedMs=$elapsedMs textLength=${text.length} lang=${result.lang}",
                )
            }
            text.ifEmpty { null }
        } finally {
            stream.release()
        }
    }

    /**
     * TextPostProcessor owns the punctuation model, correction rules, mode handling and
     * capitalization; the engine applies the mode-specific finishing pass and the user's
     * capitalization on top so both settings still take effect when the punctuation model
     * is unavailable. Every step is idempotent, so double application is harmless.
     */
    private fun applyPostProcessing(raw: String): String {
        val processed = postProcessor.process(raw)
        val punctuated = TextNormalizer.applyPunctuationMode(processed, settings.effectivePunctuationMode)
        return TextNormalizer.capitalize(punctuated, settings.capitalization)
    }

    @Synchronized
    override fun release() {
        audio.reset()
        vadSegmentCount = 0
        segmenter = null
        postProcessor.release()
        vad?.release()
        vad = null
        recognizer?.release()
        recognizer = null
    }

    private companion object {
        const val TAG = "Voxstroke"
        const val SAMPLE_RATE = 16_000
        const val VAD_MIN_SPEECH_SECONDS = 0.25f
        const val VAD_PRE_ROLL_SECONDS = 0.2f
        const val VAD_MAX_SPEECH_SECONDS = 15.0f
        const val VAD_WINDOW_SAMPLES = 512
        const val FALLBACK_BUFFER_SECONDS = 30
        const val FALLBACK_BUFFER_SAMPLES = SAMPLE_RATE * FALLBACK_BUFFER_SECONDS
        const val PROVIDER_CPU = "cpu"
        const val PROVIDER_QNN = "qnn"
        const val PROVIDER_NNAPI = "nnapi"
        const val QNN_BACKEND_LIB = "libQnnHtp.so"
    }
}

/**
 * VAD cut no segment. The whole recording is decoded only when it still holds speech evidence, so
 * short words below the segmentation minimum are kept while silence never reaches the model
 * (SenseVoice turns short silent recordings into 1–6 characters of text).
 */
internal fun shouldDecodeFullRecording(vadSegmentCount: Int, bufferedSampleCount: Int, speechFrameCount: Int): Boolean =
    vadSegmentCount == 0 && bufferedSampleCount > 0 && speechFrameCount >= FALLBACK_MIN_SPEECH_FRAMES

/** Two VAD frames are 64 ms; a single frame above the threshold is a click, not speech. */
private const val FALLBACK_MIN_SPEECH_FRAMES = 2
