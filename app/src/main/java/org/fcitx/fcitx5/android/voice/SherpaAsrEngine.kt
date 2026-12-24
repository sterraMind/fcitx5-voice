package org.fcitx.fcitx5.android.voice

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
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

internal class SherpaAsrEngine(
    private val model: ResolvedModel,
    private val settings: AsrSettings,
    punctuation: PunctuationProcessor? = null,
) : AsrEngine {
    private val audio = AudioBuffer(FALLBACK_BUFFER_SAMPLES)
    private val postProcessor = TextPostProcessor(punctuation, settings)
    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private var segmenter: SileroVadSegmenter? = null
    private var vadSegmentCount = 0

    @Synchronized
    override fun init() {
        if (recognizer != null) return
        Log.i(TAG, "MODEL_INIT_START id=${model.definition.id} family=${model.definition.family}")
        val vadPath = model.files["vad"] ?: error("Model ${model.definition.id} has no VAD file")
        val newVad = Vad(
            config = VadModelConfig(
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
            ),
        )
        try {
            newVad.acceptWaveform(FloatArray(VAD_WINDOW_SAMPLES))
            newVad.reset()
            recognizer = OfflineRecognizer(
                config = OfflineRecognizerConfig(
                    modelConfig = buildModelConfig(model.files),
                    decodingMethod = "greedy_search",
                ),
            )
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
                    "punctuation=${settings.usePunctuation} " +
                    "vadThreshold=${settings.vadThreshold} endpointSilence=${settings.vadMinSilenceSeconds}",
        )
    }

    private fun buildModelConfig(files: Map<String, String>): OfflineModelConfig = when (model.definition.family) {
        ModelFamily.SENSE_VOICE -> OfflineModelConfig(
            senseVoice = OfflineSenseVoiceModelConfig(
                model = files.getValue("model"),
                language = settings.language.code,
                useInverseTextNormalization = settings.useInverseTextNormalization,
            ),
            tokens = files.getValue("tokens"),
            numThreads = 1,
            provider = "cpu",
        )

        ModelFamily.PARAFORMER -> OfflineModelConfig(
            paraformer = OfflineParaformerModelConfig(model = files.getValue("model")),
            tokens = files.getValue("tokens"),
            numThreads = 1,
            provider = "cpu",
        )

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
            numThreads = 1,
            provider = "cpu",
        )

        ModelFamily.FUNASR_NANO -> OfflineModelConfig(
            funasrNano = OfflineFunAsrNanoModelConfig(
                encoderAdaptor = files.getValue("encoderAdaptor"),
                llm = files.getValue("llm"),
                embedding = files.getValue("embedding"),
                tokenizer = files.getValue("tokenizer"),
                systemPrompt = "",
                userPrompt = "",
                maxNewTokens = 128,
                temperature = 0f,
                topP = 1f,
                seed = 0,
                language = settings.language.code,
                itn = settings.useInverseTextNormalization,
                hotwords = "",
            ),
            tokens = files.getValue("tokenizer"),
            numThreads = 1,
            provider = "cpu",
        )

        ModelFamily.QWEN3_ASR -> OfflineModelConfig(
            qwen3Asr = OfflineQwen3AsrModelConfig(
                convFrontend = files.getValue("convFrontend"),
                encoder = files.getValue("encoder"),
                decoder = files.getValue("decoder"),
                tokenizer = files.getValue("tokenizer"),
                maxTotalLen = 512,
                maxNewTokens = 128,
                temperature = 0f,
                topP = 1f,
                seed = 0,
                hotwords = "",
            ),
            tokens = files.getValue("tokenizer"),
            numThreads = 1,
            provider = "cpu",
        )

        null -> error("Model ${model.definition.id} has no family")
    }

    private fun whisperLanguage(): String = when (settings.language) {
        RecognitionLanguage.AUTO -> "auto"
        RecognitionLanguage.MANDARIN -> "zh"
        RecognitionLanguage.CANTONESE -> "yue"
        RecognitionLanguage.ENGLISH -> "en"
        RecognitionLanguage.JAPANESE -> "ja"
        RecognitionLanguage.KOREAN -> "ko"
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
            if (shouldDecodeFullRecording(vadSegmentCount, samples.size)) {
                Log.w(TAG, "VAD_FALLBACK samples=${samples.size}")
                decode(samples.toNormalizedFloatArray())?.let(::listOf).orEmpty()
            } else {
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
            val text = postProcessor.process(result.text.cleanTranscript())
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
        const val TAG = "FCITX5-SENSEVOICE"
        const val SAMPLE_RATE = 16_000
        const val VAD_MIN_SPEECH_SECONDS = 0.25f
        const val VAD_PRE_ROLL_SECONDS = 0.2f
        const val VAD_MAX_SPEECH_SECONDS = 15.0f
        const val VAD_WINDOW_SAMPLES = 512
        const val FALLBACK_BUFFER_SECONDS = 30
        const val FALLBACK_BUFFER_SAMPLES = SAMPLE_RATE * FALLBACK_BUFFER_SECONDS
    }
}

internal fun shouldDecodeFullRecording(vadSegmentCount: Int, bufferedSampleCount: Int): Boolean =
    vadSegmentCount == 0 && bufferedSampleCount > 0
