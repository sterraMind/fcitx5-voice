package io.github.sterramind.voxstroke

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import androidx.core.content.ContextCompat
import android.widget.TextView
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class VoiceInputMethodService : InputMethodService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val asrExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "voxstroke-asr")
    }
    private lateinit var statusView: TextView
    private lateinit var voiceWaveView: VoiceWaveView
    private lateinit var microphoneButton: ImageButton
    private lateinit var deleteButton: ImageButton
    private lateinit var hintView: TextView
    private lateinit var loadingSkeleton: View
    private lateinit var loadingSheen: View
    private var sheenAnimator: ObjectAnimator? = null
    private var recordingStartedAtMs = 0L
    private var capturedSamples = 0
    private var recognizedSegments = 0
    private var committedSegments = 0
    private var recordingSessionActive = false
    private var recognizeWhenStopped = false
    private var recordingCancelled = false
    private var asrInitializing = false
    private var asrReady = false
    private var asrInitError: String? = null
    private var loadedAsrSettings: AsrSettings? = null
    private var loadedUiLanguage: UiLanguage? = null
    private var loadedNightMode = -1
    private var asrInitializationGeneration = 0L
    private var inputSession = 0L
    private var recordingGeneration = 0L
    private var inputViewActive = false
    private var voiceState = VoiceState.IDLE
    private var microphonePressed = false
    private var longPressTriggered = false
    private var deletePressed = false
    private var deleteRepeating = false

    /**
     * 已初始化识别引擎的 LRU 缓存（上限 2 个）：切回用过的模型时直接复用，不必重新加载 ONNX。
     * 淘汰/清空时由 [RecognizerCache] 回调 [SherpaAsrEngine.release] 归还内存。
     * 与本地 ASR 服务共享同一实例（见 [AsrEngineHost]），两侧不会各自加载一份模型。
     */
    /**
     * 已初始化识别引擎的 LRU 缓存（上限 2 个）：切回用过的模型时直接复用，不必重新加载 ONNX。
     * 淘汰/清空时由 [RecognizerCache] 回调 [SherpaAsrEngine.release] 归还内存。
     * 与本地 ASR 服务共享同一实例（见 [AsrEngineHost]），两侧不会各自加载一份模型。
     */
    private val engineCache: RecognizerCache<SherpaAsrEngine> get() = AsrEngineHost.cache

    /** 空闲释放引擎时清掉本服务持有的引擎引用。 */
    private val engineReleaseListener = { asrEngine = null }

    private lateinit var engineResidency: EngineResidency

    private val residencyScheduler = object : ResidencyScheduler {
        override fun postDelayed(delayMillis: Long, action: Runnable) {
            mainHandler.postDelayed(action, delayMillis)
        }

        override fun removeCallbacks(action: Runnable) {
            mainHandler.removeCallbacks(action)
        }
    }

    private val settingsPrefsListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                AppSettings.KEY_MODEL_RESIDENCY -> onResidencySettingChanged()
                in AppSettings.ASR_PREF_KEYS -> prewarmAsr("settings_changed")
            }
        }

    private val longPressRunnable = Runnable {
        if (microphonePressed && recorder().state in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) {
            if (beginRecording()) {
                longPressTriggered = true
                Log.i(TAG, "MIC_GESTURE mode=hold action=start")
                microphoneButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    private val deleteRepeatRunnable = object : Runnable {
        override fun run() {
            if (!deletePressed) return
            if (!deleteRepeating) {
                deleteRepeating = true
                deleteButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                Log.d(TAG, "DELETE_KEY mode=repeat action=start")
            }
            deletePreviousCharacter()
            mainHandler.postDelayed(this, DELETE_REPEAT_INTERVAL_MS)
        }
    }

    @Volatile
    private var destroyed = false

    @Volatile
    private var asrEngine: AsrEngine? = null

    @Volatile
    private var recorderInstance: AudioRecorder? = null

    @Volatile
    private var recorderSettings: AsrSettings? = null

    private fun recorder(): AudioRecorder {
        recorderInstance?.let { return it }
        val settings = AppSettings(this).load()
        return buildRecorder(settings).also {
            recorderInstance = it
            recorderSettings = settings
        }
    }

    private fun buildRecorder(settings: AsrSettings): AudioRecorder = PcmAudioRecorder(
        onStateChanged = { state -> postToMain { onRecorderStateChanged(state) } },
        onError = { error -> postToMain { showRecorderError(error) } },
        audioSource = settings.audioSource,
        echoCancellation = settings.echoCancellation,
    )

    private fun reloadRecorderIfAudioSettingsChanged(settings: AsrSettings) {
        val current = recorderInstance ?: return
        val loaded = recorderSettings ?: return
        if (loaded.audioSource == settings.audioSource && loaded.echoCancellation == settings.echoCancellation) return
        if (current.state != AudioRecorderState.IDLE) return
        current.release()
        recorderInstance = buildRecorder(settings)
        recorderSettings = settings
        Log.i(TAG, "RECORDER_REBUILT source=${settings.audioSource.code} aec=${settings.echoCancellation}")
    }

    // The service's own resources are frozen at creation, so a language or theme change in Settings
    // never reaches them. Derive the UI context from the service context (real display metrics) and
    // apply current preferences on every call.
    private fun uiContext(): Context = wrapUiTheme(this)

    @Volatile
    private var debugRecorder: DebugRecorder? = null
    /** 最近一次缓存命中（模型切换）耗时毫秒；-1 表示未测量。录制开始时交给 DebugRecorder 写入 meta.json。 */
    @Volatile
    private var lastModelSwitchMs: Long = -1L
    @Volatile
    private var llmProvider: LLMProvider? = null
    /** 上次记录 REMOTE_ASR_ENABLED 的端点（host:port）；避免重复刷屏。 */
    @Volatile
    private var lastRemoteAsrEndpoint: String? = null
    /** 远程模式的会话级音频缓冲：录音期间累积 PCM16 样本，只在内存中。 */
    private var remoteAudioBuffer: RemoteAudioBuffer? = null
    /** 远程模式的录音代次；上传结果回填前校验，防止串写到新的输入框。 */
    @Volatile
    private var remoteUploadGeneration = 0L

    private fun refineWithLlm(text: String): String {
        val provider = llmProvider ?: return text
        return provider.refine(text)
    }

    override fun onCreate() {
        super.onCreate()
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(AppSettings(this).loadUiTheme().appCompatMode)
        window?.window?.configureDisplayCutout()
        engineResidency = AsrEngineHost.residency(this, residencyScheduler, releaseEngines = ::releaseLoadedEngines)
        AsrEngineHost.imeBusyProvider = { isRecognitionBusy() }
        AsrEngineHost.addReleaseListener(engineReleaseListener)
        AsrEngineHost.evictListener = { onEngineEvicted() }
        applicationContext
            .getSharedPreferences(AppSettings.PREFERENCES_NAME, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(settingsPrefsListener)
        Log.i(TAG, "IME_CREATED")
        if (remoteAsrMode()) {
            // 远程模式：不加载任何本地 ASR 模型（openspec remote-asr-service）。
            logRemoteAsrEnabled()
        } else {
            initializeAsr(trigger = "process_start")
        }
    }

    /** 远程模式判定：开关开启即远程，非法地址也不做本地回退（错误在请求阶段提示）。 */
    private fun remoteAsrMode(): Boolean =
        VoiceAsrMode.decide(AppSettings(this).loadRemoteAsrSettings().enabled) == VoiceAsrMode.REMOTE_SERVICE

    /** 远程模式生效时记录一次端点（host:port，不含路径）；端点变更后再次记录。 */
    private fun logRemoteAsrEnabled() {
        val settings = AppSettings(this).loadRemoteAsrSettings()
        val endpoint = try {
            VoiceAsrMode.endpointOf(settings.baseUrl)
        } catch (error: IllegalArgumentException) {
            null
        }
        val hostPort = endpoint?.let { "${it.host}:${if (it.port == -1) defaultPortOf(it.protocol) else it.port}" }
            ?: "unset"
        if (hostPort != lastRemoteAsrEndpoint) {
            lastRemoteAsrEndpoint = hostPort
            Log.i(TAG, "REMOTE_ASR_ENABLED host=$hostPort")
        }
    }

    private fun defaultPortOf(protocol: String): Int = if (protocol == "https") 443 else 80

    override fun onCreateInputView(): View = inflateInputView()

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        refreshInputViewIfUiChanged()
        inputSession++
        inputViewActive = true
        engineResidency.acquire(OWNER_IME)
        reloadAsrIfSettingsChanged()
        // 空闲到期释放过引擎后，面板重新打开时立即重新加载，而不是等到用户点麦克风。
        if (asrEngine == null && !asrInitializing) {
            initializeAsr(trigger = "panel_open")
        }
        if (::statusView.isInitialized && recorder().state == AudioRecorderState.IDLE && !recordingSessionActive) {
            renderIdleState()
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // 面板可见即持有 owner，防御性覆盖：某些路径不经过 onStartInputView。
        engineResidency.acquire(OWNER_IME)
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        engineResidency.release(OWNER_IME)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshInputViewIfUiChanged()
    }

    // Rebuilding the panel would drop an in-progress recording, so defer language/night-mode switches until idle.
    private fun refreshInputViewIfUiChanged() {
        val uiLanguage = currentUiLanguage(this)
        val nightMode = uiContext().resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (loadedUiLanguage == uiLanguage && loadedNightMode == nightMode) return
        if (recorder().state != AudioRecorderState.IDLE || recordingSessionActive) return
        loadedUiLanguage = uiLanguage
        loadedNightMode = nightMode
        if (::statusView.isInitialized) setInputView(inflateInputView())
    }

    private fun inflateInputView(): View =
        LayoutInflater.from(uiContext()).inflate(R.layout.input_view, null).also { view ->
            view.applyImePanelInsets()
            statusView = view.findViewById(R.id.status)
            hintView = view.findViewById(R.id.status_hint)
            loadingSkeleton = view.findViewById(R.id.loading_skeleton)
            loadingSheen = view.findViewById(R.id.loading_sheen)
            voiceWaveView = view.findViewById(R.id.voice_wave)
            view.findViewById<ImageButton>(R.id.back).setOnClickListener {
                returnToPreviousInputMethod()
            }
            deleteButton = view.findViewById<ImageButton>(R.id.delete).apply {
                setOnClickListener {
                    deletePreviousCharacter()
                    Log.d(TAG, "DELETE_KEY mode=tap")
                }
                setOnTouchListener(::onDeleteTouch)
            }
            microphoneButton = view.findViewById<ImageButton>(R.id.microphone).apply {
                setOnClickListener { toggleRecording() }
                setOnTouchListener(::onMicrophoneTouch)
            }
            view.findViewById<ImageButton>(R.id.enter).setOnClickListener { sendEnterOrEditorAction() }
            view.findViewById<ImageButton>(R.id.space_key).setOnClickListener {
                currentInputConnection?.commitText(" ", 1)
            }
            view.findViewById<ImageButton>(R.id.settings_button).setOnClickListener {
                startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            renderIdleState()
        }

    override fun onFinishInputView(finishingInput: Boolean) {
        inputViewActive = false
        inputSession++
        recordingGeneration++
        recognizeWhenStopped = false
        recordingCancelled = false
        stopDeleteRepeat()
        stopSheen()
        recorder().stop()
        resetAsr()
        engineResidency.release(OWNER_IME)
        super.onFinishInputView(finishingInput)
    }

    private fun isRecognitionBusy(): Boolean {
        val state = recorderInstance?.state ?: return recordingSessionActive
        return state in setOf(
            AudioRecorderState.STARTING,
            AudioRecorderState.RECORDING,
            AudioRecorderState.STOPPING,
        ) || recordingSessionActive
    }

    private fun releaseLoadedEngines() {
        executeAsr {
            val released = engineCache.readyModelIds().size
            // The plain releaser keeps the eviction callback out of this path, so the purge below
            // runs once instead of once per engine plus once here.
            engineCache.release(releaser = { it.release() })
            asrEngine = null
            // 缓存与本地 ASR 服务共享，释放后清掉服务持有的引擎引用。
            AsrEngineHost.notifyReleaseListeners()
            val nativeAllocKiB = Debug.getNativeHeapAllocatedSize() / 1024
            val pssKiB = Debug.getPss()
            val (purgeMode, purgeMs) = purgeNativeHeap()
            Log.i(
                TAG,
                "RESIDENCY_RELEASE releasedEngines=$released nativeAllocKiB=$nativeAllocKiB pssKiB=$pssKiB " +
                    "purgeMode=$purgeMode purgeMs=$purgeMs " +
                    "nativeAllocAfterPurgeKiB=${Debug.getNativeHeapAllocatedSize() / 1024} " +
                    "pssAfterPurgeKiB=${Debug.getPss()}",
            )
        }
    }

    /** 归还系统本地分配器保留的空闲页面；只在 asrExecutor 线程调用。返回（归还方式，耗时毫秒）。 */
    private fun purgeNativeHeap(): Pair<Int, Long> {
        val startedAtNanos = System.nanoTime()
        val mode = NativeHeapRelease.release()
        return mode to (System.nanoTime() - startedAtNanos) / 1_000_000
    }

    /** LRU 淘汰一个引擎后的内存回收；只由缓存淘汰路径触发，销毁路径用显式 releaser 避开它。 */
    private fun onEngineEvicted() {
        val (purgeMode, purgeMs) = purgeNativeHeap()
        Log.i(TAG, "ENGINE_EVICTED purgeMode=$purgeMode purgeMs=$purgeMs")
    }
    private fun onResidencySettingChanged() {
        // 档位变化：常驻档会取消排程，其余档位按新空闲时长重排（面板使用中则不排程）。
        engineResidency.scheduleIdleRelease()
    }

    override fun onDestroy() {
        destroyed = true
        applicationContext
            .getSharedPreferences(AppSettings.PREFERENCES_NAME, Context.MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(settingsPrefsListener)
        AsrEngineHost.removeReleaseListener(engineReleaseListener)
        AsrEngineHost.evictListener = null
        AsrEngineHost.imeBusyProvider = null
        // 本地 ASR 服务还在跑时引擎缓存归它管：这里只清掉自己的引用，不释放共享引擎。
        val serverRunning = AsrServerService.isRunning
        if (!serverRunning) {
            EngineResidency.reset()
        }
        debugRecorder?.finish((System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L))
        debugRecorder = null
        recorder().release()
        asrExecutor.execute {
            // The process is going away: release the engines without the eviction callback's purge.
            if (!serverRunning) {
                engineCache.release(releaser = { it.release() })
            }
            asrEngine = null
        }
        asrExecutor.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        Log.i(TAG, "IME_DESTROYED")
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            val keepModelId = loadedAsrSettings?.modelId ?: ""
            // This is the only path that drops cached engines without going through the
            // residency scheduler, so it has to leave a trace in the debug log.
            Log.i(TAG, "TRIM_MEMORY level=$level keepModelId=$keepModelId")
            asrExecutor.execute {
                val released = engineCache.releaseExcept(keepModelId, releaser = { it.release() })
                val nativeAllocKiB = Debug.getNativeHeapAllocatedSize() / 1024
                val pssKiB = Debug.getPss()
                val (purgeMode, purgeMs) = if (released > 0) purgeNativeHeap() else 0 to 0L
                Log.i(
                    TAG,
                    "TRIM_RELEASE releasedEngines=$released nativeAllocKiB=$nativeAllocKiB pssKiB=$pssKiB " +
                        "purgeMode=$purgeMode purgeMs=$purgeMs " +
                        "nativeAllocAfterPurgeKiB=${Debug.getNativeHeapAllocatedSize() / 1024} " +
                        "pssAfterPurgeKiB=${Debug.getPss()}",
                )
            }
        }
    }

    private fun toggleRecording() {
        when (recorder().state) {
            AudioRecorderState.STARTING,
            AudioRecorderState.RECORDING,
                -> recorder().stop()

            AudioRecorderState.IDLE,
            AudioRecorderState.ERROR,
                -> beginRecording()

            AudioRecorderState.STOPPING -> Unit
        }
    }

    private fun beginRecording(): Boolean {
        if (remoteAsrMode()) {
            // 远程模式：本地引擎状态不参与判定，麦克风权限与录音器状态照常校验。
            if (!hasMicrophonePermission()) {
                openPermissionActivity()
                return false
            }
            if (recorder().state !in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) return false
            startRecording()
            return true
        }
        if (!asrReady) {
            if (!asrInitializing) initializeAsr(trigger = "panel_open")
            return false
        }
        if (!hasMicrophonePermission()) {
            openPermissionActivity()
            return false
        }
        if (recorder().state !in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) return false
        startRecording()
        return true
    }

    private fun onMicrophoneTouch(view: View, event: MotionEvent): Boolean {
        if (!view.isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                microphonePressed = true
                longPressTriggered = false
                if (recorder().state in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) {
                    mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                microphonePressed = false
                mainHandler.removeCallbacks(longPressRunnable)
                if (longPressTriggered) {
                    if (recorder().state in setOf(AudioRecorderState.STARTING, AudioRecorderState.RECORDING)) {
                        Log.i(TAG, "MIC_GESTURE mode=hold action=stop")
                        recorder().stop()
                    }
                } else {
                    Log.i(TAG, "MIC_GESTURE mode=toggle action=click")
                    view.performClick()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                microphonePressed = false
                mainHandler.removeCallbacks(longPressRunnable)
                if (longPressTriggered) cancelRecording()
                return true
            }
        }
        return false
    }

    private fun onDeleteTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                deletePressed = true
                deleteRepeating = false
                view.isPressed = true
                mainHandler.postDelayed(deleteRepeatRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }

            MotionEvent.ACTION_UP -> {
                val wasRepeating = deleteRepeating
                stopDeleteRepeat()
                view.isPressed = false
                if (!wasRepeating) view.performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                stopDeleteRepeat()
                view.isPressed = false
                return true
            }
        }
        return false
    }

    private fun stopDeleteRepeat() {
        val wasRepeating = deleteRepeating
        deletePressed = false
        deleteRepeating = false
        mainHandler.removeCallbacks(deleteRepeatRunnable)
        if (wasRepeating) Log.d(TAG, "DELETE_KEY mode=repeat action=stop")
    }

    private fun deletePreviousCharacter() {
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    // Runs the field's own action (Send, Go, Search, Done) when it has one; otherwise inserts a new line.
    private fun sendEnterOrEditorAction() {
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        val actionAvailable = action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        if (actionAvailable && options and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun returnToPreviousInputMethod() {
        val previous = switchToPreviousInputMethod()
        if (!previous) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
        Log.i(TAG, "IME_SWITCH_BACK previous=$previous pickerFallback=${!previous}")
    }

    private fun startRecording() {
        if (remoteAsrMode()) {
            startRemoteRecording()
            return
        }
        val engine = asrEngine ?: return
        // 识别开始：取消空闲排程，防止识别过程中引擎被释放。
        engineResidency.acquire(OWNER_IME)
        val recognitionInputSession = inputSession
        val generation = ++recordingGeneration
        asrExecutor.execute { engine.reset() }
        capturedSamples = 0
        recognizedSegments = 0
        committedSegments = 0
        recordingSessionActive = true
        recognizeWhenStopped = true
        recordingCancelled = false
        recordingStartedAtMs = System.currentTimeMillis()
        val settings = loadedAsrSettings ?: AppSettings(this).load()
        debugRecorder = if (settings.debugModeEnabled) DebugRecorder(applicationContext, settings) else null
        // 面板打开时的缓存命中发生在录制开始之前，把最近一次切换耗时带入本会话的调试记录。
        if (lastModelSwitchMs >= 0) {
            debugRecorder?.recordModelSwitchLatency(lastModelSwitchMs)
            lastModelSwitchMs = -1L
        }
        val llm = AppSettings(this).loadLlmSettings()
        llmProvider = if (llm.enabled && llm.baseUrl.isNotBlank() && llm.model.isNotBlank()) {
            OpenAiCompatibleLLMProvider(llm.baseUrl, llm.apiKey, llm.model)
        } else {
            null
        }
        Log.i(TAG, "RECORD_START sampleRate=$SAMPLE_RATE channel=mono encoding=pcm16")
        recorder().start { samples ->
            capturedSamples += samples.size
            debugRecorder?.appendAudio(samples)
            executeAsr {
                try {
                    engine.acceptAudio(samples).forEach { rawText ->
                        val text = refineWithLlm(rawText)
                        debugRecorder?.recordSegment(rawText, text)
                        postToMain { commitSegment(text, recognitionInputSession, generation) }
                    }
                } catch (error: Throwable) {
                    onAsrFailure(error, generation)
                }
            }
            val audioLevels = pcmAudioLevels(samples)
            postToMain {
                if (inputViewActive && recorder().state == AudioRecorderState.RECORDING && viewsInitialized()) {
                    voiceWaveView.setAudioLevels(audioLevels)
                }
            }
        }
    }

    /**
     * 远程模式的录音：样本只累积到内存缓冲（openspec remote-asr-service），
     * 不做本地 VAD 分段与推理；停止后在 [finishRemoteRecognition] 单次上传。
     */
    private fun startRemoteRecording() {
        val generation = ++recordingGeneration
        capturedSamples = 0
        recognizedSegments = 0
        committedSegments = 0
        recordingSessionActive = true
        recognizeWhenStopped = true
        recordingCancelled = false
        recordingStartedAtMs = System.currentTimeMillis()
        val settings = loadedAsrSettings ?: AppSettings(this).load()
        debugRecorder = if (settings.debugModeEnabled) DebugRecorder(applicationContext, settings) else null
        // 远程模式的服务端按它自己的设置处理标点与替换规则，返回文本原样上屏，不做本地润色。
        llmProvider = null
        val buffer = RemoteAudioBuffer(maxSamples = RemoteAudioBuffer.maxSamplesForWavLimit(RemoteAsrClient.MAX_AUDIO_BYTES))
        remoteAudioBuffer = buffer
        Log.i(TAG, "RECORD_START sampleRate=$SAMPLE_RATE channel=mono encoding=pcm16 mode=remote")
        recorder().start { samples ->
            capturedSamples += samples.size
            debugRecorder?.appendAudio(samples)
            buffer.append(samples)
            val audioLevels = pcmAudioLevels(samples)
            postToMain {
                if (inputViewActive && recorder().state == AudioRecorderState.RECORDING && viewsInitialized()) {
                    voiceWaveView.setAudioLevels(audioLevels)
                }
            }
        }
    }

    /**
     * 远程模式识别：整段音频编码为 WAV 后上传到云端接口，返回文本原样上屏。
     * 失败在状态行提示，不回退本地模型，不上屏任何文本。
     */
    private fun finishRemoteRecognition() {
        val buffer = remoteAudioBuffer
        remoteAudioBuffer = null
        val generation = recordingGeneration
        val recognitionInputSession = inputSession
        val overflow = buffer?.isOverflowed() ?: false
        val samples = buffer?.takeIfComplete()
        if (samples == null) {
            if (!overflow) {
                // 没有录到音频：与本地模式的空结果一致。
                Log.i(TAG, "REMOTE_ASR_FAILED reason=empty_audio")
                voiceState = VoiceState.RESULT
                showStatus(text(R.string.status_empty_result), text(R.string.status_empty_result_hint))
                setMicrophoneAppearance(recording = false, enabled = true)
            } else {
                Log.i(TAG, "REMOTE_ASR_FAILED reason=audio_too_large")
                voiceState = VoiceState.ERROR
                showStatus(
                    text(R.string.status_remote_asr_failed),
                    text(R.string.status_remote_error_audio_too_large),
                )
                setMicrophoneAppearance(recording = false, enabled = true)
            }
            return
        }
        voiceState = VoiceState.PROCESSING
        showStatus(text(R.string.status_remote_processing), busy = true)
        setMicrophoneAppearance(recording = false, enabled = false)
        val settings = AppSettings(this).loadRemoteAsrSettings()
        asrExecutor.execute {
            try {
                val client = RemoteAsrClient(settings.baseUrl, settings.token)
                val wavBytes = PcmWav.encodeWav(samples)
                Log.i(TAG, "REMOTE_ASR_REQUEST bytes=${wavBytes.size}")
                val startedAtNanos = System.nanoTime()
                val responseText = client.transcribe(wavBytes)
                val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
                Log.i(TAG, "REMOTE_ASR_DONE http=200 ms=$elapsedMs")
                postToMain {
                    if (generation != recordingGeneration) return@postToMain
                    debugRecorder?.recordSegment(responseText, responseText)
                    val recorder = debugRecorder
                    debugRecorder = null
                    recorder?.finish((System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L))
                    commitSegment(responseText, recognitionInputSession, generation)
                    if (committedSegments == recognizedSegments) renderIdleState()
                    setMicrophoneAppearance(recording = false, enabled = true)
                }
            } catch (error: RemoteAsrException) {
                onRemoteAsrFailure(error, generation)
            } catch (error: Throwable) {
                onRemoteAsrFailure(RemoteAsrException(RemoteAsrFailure.NETWORK_ERROR, error), generation)
            }
        }
    }

    /** 远程识别失败：只记日志并在状态行提示原因；不提交文本、不回退本地模型。 */
    private fun onRemoteAsrFailure(error: RemoteAsrException, generation: Long) {
        val httpPart = error.httpCode?.let { " http=$it" }.orEmpty()
        Log.i(TAG, "REMOTE_ASR_FAILED reason=${error.reason.code}$httpPart")
        postToMain {
            if (generation != recordingGeneration) return@postToMain
            voiceState = VoiceState.ERROR
            showStatus(
                text(R.string.status_remote_asr_failed),
                text(R.string.status_remote_asr_failed_hint, remoteFailureHint(error.reason)),
            )
            setMicrophoneAppearance(recording = false, enabled = true)
        }
    }

    /** 失败原因 → 状态行提示文案；映射保持稳定，便于用户对照服务端配置。 */
    private fun remoteFailureHint(reason: RemoteAsrFailure): Int = when (reason) {
        RemoteAsrFailure.AUTH_REJECTED -> R.string.status_remote_error_auth
        RemoteAsrFailure.NETWORK_ERROR, RemoteAsrFailure.TIMEOUT -> R.string.status_remote_error_network
        RemoteAsrFailure.SERVER_REJECTED, RemoteAsrFailure.SERVER_ERROR, RemoteAsrFailure.BAD_REQUEST ->
            R.string.status_remote_error_server
        RemoteAsrFailure.INVALID_URL, RemoteAsrFailure.INVALID_RESPONSE -> R.string.status_remote_error_config
        RemoteAsrFailure.AUDIO_TOO_LARGE -> R.string.status_remote_error_audio_too_large
        RemoteAsrFailure.EMPTY_AUDIO -> R.string.status_empty_result_hint
    }

    private fun onRecorderStateChanged(state: AudioRecorderState) {
        if (!::statusView.isInitialized) return
        when (state) {
            AudioRecorderState.IDLE -> {
                if (recordingSessionActive) {
                    recordingSessionActive = false
                    val elapsedMs = (System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L)
                    Log.i(TAG, "RECORD_STOP durationMs=$elapsedMs samples=$capturedSamples")
                    if (recognizeWhenStopped) {
                        recognizeWhenStopped = false
                        if (remoteAsrMode()) {
                            finishRemoteRecognition()
                        } else {
                            finishRecognition()
                        }
                    } else {
                        remoteAudioBuffer?.clear()
                        debugRecorder = null
                        resetAsr()
                        if (recordingCancelled) {
                            recordingCancelled = false
                            renderCancelledState()
                        } else {
                            renderIdleState()
                        }
                    }
                    // 识别会话结束：异步预热当前设置对应的模型，保证下一次会话立即可用。
                    prewarmAsr("session_end")
                } else {
                    renderIdleState()
                }
            }

            AudioRecorderState.STARTING -> {
                voiceState = VoiceState.STARTING
                showStatus(text(R.string.status_starting))
                setMicrophoneAppearance(recording = true, enabled = true)
            }

            AudioRecorderState.RECORDING -> {
                voiceState = VoiceState.RECORDING
                showStatus(text(R.string.status_listening), text(R.string.status_listening_hint))
                setMicrophoneAppearance(recording = true, enabled = true)
            }

            AudioRecorderState.STOPPING -> {
                voiceState = VoiceState.STOPPING
                showStatus(text(R.string.status_stopping))
                setMicrophoneAppearance(recording = true, enabled = false)
            }

            AudioRecorderState.ERROR -> Unit
        }
    }

    private fun renderIdleState() {
        if (!viewsInitialized()) return
        voiceState = VoiceState.IDLE
        when {
            asrInitializing -> {
                showStatus(
                    text(R.string.status_model_initializing),
                    text(R.string.status_model_initializing_hint),
                    busy = true,
                )
                setMicrophoneAppearance(recording = false, enabled = false)
            }

            asrInitError != null -> {
                voiceState = VoiceState.ERROR
                val hint = asrInitError?.take(120)?.let { "$it · ${text(R.string.status_asr_init_failed_hint)}" }
                    ?: text(R.string.status_asr_init_failed_hint)
                showStatus(
                    text(R.string.status_asr_init_failed),
                    hint,
                )
                setMicrophoneAppearance(recording = false, enabled = true)
            }

            !hasMicrophonePermission() -> {
                showStatus(text(R.string.status_permission_required), text(R.string.status_permission_required_hint))
                setMicrophoneAppearance(recording = false, enabled = true)
            }

            else -> {
                showStatus(text(R.string.status_ready), text(R.string.status_ready_hint))
                setMicrophoneAppearance(recording = false, enabled = true)
            }
        }
    }

    private fun showRecorderError(error: Throwable) {
        recordingSessionActive = false
        recognizeWhenStopped = false
        recordingCancelled = false
        recordingGeneration++
        resetAsr()
        Log.e(TAG, "RECORD_FAILED", error)
        if (::statusView.isInitialized) {
            voiceState = VoiceState.ERROR
            showStatus(
                text(R.string.status_recording_failed),
                text(R.string.status_recording_failed_hint, error.message ?: error.javaClass.simpleName),
            )
            setMicrophoneAppearance(recording = false, enabled = true)
        }
    }

    private fun cancelRecording() {
        if (!voiceState.canCancelRecording) return
        recognizeWhenStopped = false
        recordingCancelled = true
        recordingGeneration++
        remoteAudioBuffer?.clear()
        Log.i(TAG, "RECORD_CANCEL")
        recorder().stop()
    }

    private fun renderCancelledState() {
        if (!viewsInitialized()) return
        voiceState = VoiceState.IDLE
        showStatus(text(R.string.status_cancelled))
        setMicrophoneAppearance(recording = false, enabled = true)
    }

    private fun reloadAsrIfSettingsChanged() {
        val settings = AppSettings(this).load()
        reloadRecorderIfAudioSettingsChanged(settings)
        if (settings != loadedAsrSettings) initializeAsr(settings, trigger = "panel_open")
    }

    /**
     * 会话入口的识别器装载：命中缓存直接激活，否则后台构建（面板显示初始化状态）。
     * [trigger] 仅用于日志，便于从 logcat 验证预热时序。
     */
    private fun initializeAsr(
        settings: AsrSettings = AppSettings(this).load(),
        trigger: String = "init",
    ) {
        // 远程模式下不加载、不预热任何本地 ASR 模型（openspec remote-asr-service）。
        if (remoteAsrMode()) {
            // 仅同步设置快照（调试开关等），不触碰任何本地模型状态。
            loadedAsrSettings = settings
            logRemoteAsrEnabled()
            return
        }
        val generation = ++asrInitializationGeneration
        loadedAsrSettings = settings
        asrInitializing = true
        asrReady = false
        asrInitError = null
        if (::statusView.isInitialized) renderIdleState()
        asrExecutor.execute {
            try {
                val engine = ensureCachedEngine(settings, trigger) {
                    destroyed || generation != asrInitializationGeneration
                } ?: return@execute
                asrEngine = engine
                // 旧引擎保留在 LRU 缓存中（被淘汰时由 onEvict 释放），这里不再直接 release。
                postToMain {
                    if (generation != asrInitializationGeneration) return@postToMain
                    asrInitializing = false
                    asrReady = true
                    renderIdleState()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "MODEL_INIT_FAILED", error)
                postToMain {
                    if (generation != asrInitializationGeneration) return@postToMain
                    asrInitializing = false
                    asrReady = false
                    asrInitError = error.message ?: error.javaClass.simpleName
                    renderIdleState()
                }
            }
        }
    }

    /**
     * 设置变更/会话结束后的后台预热：与 initializeAsr 共用同一执行器与缓存语义，
     * 不触碰 asrInitializing/asrReady 等面板状态，也不改变活跃引擎引用。
     * 已就绪或缓存值仍被活跃引擎持有（重建会释放它）时跳过；构建失败只记日志。
     */
    private fun prewarmAsr(trigger: String, settings: AsrSettings = AppSettings(this).load()) {
        // 远程模式下跳过预热，不产生 WARM_* 日志（openspec remote-asr-service）。
        if (remoteAsrMode()) return
        executeAsr {
            try {
                val entry = engineCache.get(settings.modelId)
                when (val decision = decidePrewarm(entry, settings, asrEngine)) {
                    is PrewarmDecision.Skip ->
                        Log.i(TAG, "WARM_SKIP modelId=${settings.modelId} trigger=$trigger reason=${decision.reason}")

                    PrewarmDecision.Build -> ensureCachedEngine(settings, trigger) { destroyed }
                }
            } catch (error: Throwable) {
                Log.w(
                    TAG,
                    "WARM_FAILED modelId=${settings.modelId} trigger=$trigger " +
                        "error=${error.message ?: error.javaClass.simpleName}",
                )
            }
        }
    }

    /**
     * 复用或构建 [settings] 对应模型的识别器并落缓存状态；必须在 asrExecutor 上调用。
     * 命中（READY 且 meta 与设置一致）直接返回缓存值并记 MODEL_INIT_REUSED；
     * 否则记 WARM_START → WARM_READY。构建被 [isCancelled] 取消时释放新引擎、
     * 缓存项无值时标 MISSING 并返回 null；构建失败时同样标 MISSING 并抛出。
     */
    private fun ensureCachedEngine(
        settings: AsrSettings,
        trigger: String,
        isCancelled: () -> Boolean,
    ): SherpaAsrEngine? {
        val acquireStartedNanos = System.nanoTime()
        val entry = engineCache.get(settings.modelId)
        val cached = entry.value
        if (entry.state == RecognizerCache.State.READY && cached != null && entry.meta == settings) {
            // 复用已初始化的引擎：模型切换/再次输入时跳过 ONNX 加载。
            // reuseMs 是本次缓存命中的实际耗时；firstLoadMs 是该条目首次加载（构建）的耗时。
            val reuseMs = (System.nanoTime() - acquireStartedNanos) / 1_000_000
            Log.i(
                TAG,
                "MODEL_INIT_REUSED modelId=${settings.modelId} reuseMs=$reuseMs " +
                    "firstLoadMs=${entry.loadElapsedNanos / 1_000_000}",
            )
            lastModelSwitchMs = reuseMs
            debugRecorder?.recordModelSwitchLatency(reuseMs)
            return cached
        }
        val startedNanos = System.nanoTime()
        Log.i(TAG, "WARM_START modelId=${settings.modelId} trigger=$trigger")
        return try {
            val modelManager = ModelManager(this)
            val resolvedModel = modelManager.resolve(settings.modelId)
            val mode = settings.effectivePunctuationMode
            val punctuation = if (mode == PunctuationMode.AUTO || mode == PunctuationMode.SMART) {
                runCatching {
                    val punctuationModel = modelManager.punctuationModel()
                    PunctuationProcessor(
                        punctuationModel.files.getValue("model"),
                        punctuationModel.assetRoot?.let { assets },
                    )
                }.onFailure { Log.w(TAG, "PUNCTUATION_UNAVAILABLE", it) }.getOrNull()
            } else {
                null
            }
            val built = SherpaAsrEngine(
                resolvedModel,
                settings,
                punctuation,
                this@VoiceInputMethodService.applicationInfo.nativeLibraryDir,
                assets,
            )
            built.init()
            if (isCancelled()) {
                built.release()
                if (entry.value == null) engineCache.markMissing(entry, "initialization_cancelled")
                Log.i(TAG, "WARM_CANCELLED modelId=${settings.modelId} trigger=$trigger")
                return null
            }
            entry.meta = settings
            engineCache.markReady(entry, built, System.nanoTime() - startedNanos)
            Log.i(TAG, "WARM_READY modelId=${settings.modelId} loadMs=${(System.nanoTime() - startedNanos) / 1_000_000}")
            built
        } catch (error: Throwable) {
            if (entry.value == null) engineCache.markMissing(entry, error.message ?: error.javaClass.simpleName)
            throw error
        }
    }

    private fun finishRecognition() {
        if (remoteAsrMode()) {
            finishRemoteRecognition()
            return
        }
        val engine = asrEngine
        if (engine == null) {
            voiceState = VoiceState.ERROR
            showStatus(text(R.string.status_asr_unavailable), text(R.string.status_asr_unavailable_hint))
            setMicrophoneAppearance(recording = false, enabled = true)
            Log.e(TAG, "ASR_FAILED reason=engine_unavailable")
            return
        }
        voiceState = VoiceState.PROCESSING
        showStatus(text(R.string.status_processing), busy = true)
        setMicrophoneAppearance(recording = false, enabled = false)
        val recognitionInputSession = inputSession
        val generation = recordingGeneration
        asrExecutor.execute {
            try {
                val results = engine.finish()
                val recorder = debugRecorder
                debugRecorder = null
                val refined = results.map { rawText ->
                    val text = refineWithLlm(rawText)
                    recorder?.recordSegment(rawText, text)
                    text
                }
                recorder?.finish((System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L))
                postToMain {
                    if (generation != recordingGeneration) return@postToMain
                    refined.forEach { text -> commitSegment(text, recognitionInputSession, generation) }
                    if (recognizedSegments == 0) {
                        voiceState = VoiceState.RESULT
                        showStatus(text(R.string.status_empty_result), text(R.string.status_empty_result_hint))
                    } else if (committedSegments == recognizedSegments) {
                        renderIdleState()
                    }
                    setMicrophoneAppearance(recording = false, enabled = true)
                }
            } catch (error: Throwable) {
                onAsrFailure(error, generation)
            }
        }
    }

    private fun commitSegment(text: String, recognitionInputSession: Long, generation: Long) {
        if (generation != recordingGeneration) {
            Log.w(TAG, "COMMIT_FAILED reason=recording_changed textLength=${text.length}")
            return
        }
        recognizedSegments++
        if (!inputViewActive || recognitionInputSession != inputSession) {
            Log.w(TAG, "COMMIT_FAILED reason=input_session_changed textLength=${text.length}")
            showStatus(text(R.string.status_result_not_committed), text(R.string.status_result_not_committed_hint))
            return
        }

        val inputConnection = currentInputConnection
        if (inputConnection == null) {
            Log.w(TAG, "COMMIT_FAILED reason=no_input_connection textLength=${text.length}")
            showStatus(text(R.string.status_result_not_committed), text(R.string.status_result_not_committed_hint))
            return
        }

        val committed = runCatching { inputConnection.commitText(text, 1) }
            .onFailure { Log.e(TAG, "COMMIT_FAILED reason=exception textLength=${text.length}", it) }
            .getOrDefault(false)
        if (committed) {
            committedSegments++
            Log.i(TAG, "COMMIT_SUCCESS textLength=${text.length}")
        } else {
            Log.w(TAG, "COMMIT_FAILED reason=rejected textLength=${text.length}")
            showStatus(text(R.string.status_result_not_committed), text(R.string.status_result_not_committed_hint))
        }
    }

    private fun onAsrFailure(error: Throwable, generation: Long) {
        Log.e(TAG, "ASR_FAILED", error)
        postToMain {
            if (generation != recordingGeneration) return@postToMain
            recognizeWhenStopped = false
            recordingGeneration++
            recorder().stop()
            resetAsr()
            voiceState = VoiceState.ERROR
            showStatus(
                text(R.string.status_asr_failed),
                text(R.string.status_asr_failed_hint, error.message ?: error.javaClass.simpleName),
            )
            setMicrophoneAppearance(recording = false, enabled = true)
        }
    }

    private fun resetAsr() {
        val engine = asrEngine ?: return
        executeAsr { engine.reset() }
    }

    private fun executeAsr(action: () -> Unit) {
        if (destroyed) return
        try {
            asrExecutor.execute(action)
        } catch (error: RejectedExecutionException) {
            if (!destroyed) throw error
        }
    }

    private fun postToMain(action: () -> Unit) {
        if (!destroyed) mainHandler.post { if (!destroyed) action() }
    }

    private fun viewsInitialized(): Boolean =
        ::statusView.isInitialized && ::voiceWaveView.isInitialized && ::microphoneButton.isInitialized

    private fun text(id: Int, vararg args: Any): String = uiContext().getString(id, *args)

    // Title is the state, hint is the next action. Busy states show a gray sheen in the detail slot instead.
    // Both views stay laid out (INVISIBLE, not GONE) so the panel height never changes.
    private fun showStatus(title: String, hint: String? = null, busy: Boolean = false) {
        if (!viewsInitialized()) return
        statusView.text = title
        hintView.text = hint.orEmpty()
        hintView.visibility = if (busy) View.INVISIBLE else View.VISIBLE
        loadingSkeleton.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) loadingSkeleton.post { if (loadingSkeleton.visibility == View.VISIBLE) startSheen() } else stopSheen()
    }

    private fun startSheen() {
        val travel = loadingSkeleton.width.toFloat()
        if (travel == 0f || sheenAnimator?.isRunning == true) return
        sheenAnimator = ObjectAnimator.ofFloat(loadingSheen, View.TRANSLATION_X, -loadingSheen.width.toFloat(), travel).apply {
            duration = SHEEN_DURATION_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopSheen() {
        sheenAnimator?.cancel()
        sheenAnimator = null
        if (::loadingSheen.isInitialized) loadingSheen.translationX = 0f
    }

    private fun setMicrophoneAppearance(recording: Boolean, enabled: Boolean) {
        if (!::microphoneButton.isInitialized || !::voiceWaveView.isInitialized) return
        microphoneButton.isEnabled = enabled
        microphoneButton.setBackgroundResource(
            when {
                recording -> R.drawable.microphone_background_recording
                !enabled -> R.drawable.microphone_background_disabled
                else -> R.drawable.microphone_background_idle
            },
        )
        microphoneButton.setImageResource(if (recording) R.drawable.ic_stop else R.drawable.ic_microphone)
        microphoneButton.imageTintList = ColorStateList.valueOf(
            getColor(
                // The icon always sits on a solid disc, so it takes the on-accent colour unless the button is disabled.
                if (!enabled && !recording) R.color.voice_mic_disabled_content else R.color.voice_on_accent,
            ),
        )
        voiceWaveView.setWaveColor(
            getColor(
                when {
                    recording -> R.color.voice_wave_recording
                    !enabled -> R.color.voice_wave_disabled
                    else -> R.color.voice_wave_idle
                },
            ),
        )
        voiceWaveView.setRecording(voiceState == VoiceState.RECORDING)
        microphoneButton.contentDescription = uiContext().getString(
            when {
                !enabled -> R.string.microphone_busy
                recording -> R.string.stop_recording
                else -> R.string.start_recording
            },
        )
    }

    private fun hasMicrophonePermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun openPermissionActivity() {
        startActivity(Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(SettingsActivity.EXTRA_REQUEST_MICROPHONE_PERMISSION, true)
        })
    }

    private companion object {
        const val TAG = "Voxstroke"
        const val SAMPLE_RATE = 16_000
        const val DELETE_REPEAT_INTERVAL_MS = 100L
        const val SHEEN_DURATION_MS = 1400L
        const val OWNER_IME = "ime"
    }
}
