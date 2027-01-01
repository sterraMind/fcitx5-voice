package io.github.sterramind.voxstroke

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.ktor.server.engine.EmbeddedServer
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 本地 ASR HTTP 服务的前台服务（openspec phone-asr-http-server，design.md 决策 2/4/5）。
 *
 * - 默认关闭：只有用户在设置页打开开关后 [start] 才会被调用；[onStartCommand] 再次确认开关状态。
 * - 前台服务类型 `specialUse`，通知栏常驻并带「停止」按钮。
 * - 识别任务全部提交到单线程执行器，保证同一时间只有一个解码任务在跑。
 * - 引擎实例走 [AsrEngineHost.cache]（与输入法共享），并用 [EngineResidency] 的
 *   `acquire("server")` / `release("server")` 标记占用，空闲到期后由驻留协调器释放。
 * - 音频只在内存里解码，不落盘；日志只记录时长与段数，不输出转写文本或原始音频。
 */
internal class AsrServerService : Service(), AsrServerBackend {
    private val scheduler = object : ResidencyScheduler {
        private val handler = Handler(Looper.getMainLooper())

        override fun postDelayed(delayMillis: Long, action: Runnable) {
            handler.postDelayed(action, delayMillis)
        }

        override fun removeCallbacks(action: Runnable) {
            handler.removeCallbacks(action)
        }
    }

    private var executor: java.util.concurrent.ExecutorService? = null
    private var residency: EngineResidency? = null
    private var server: EmbeddedServer<*, *>? = null
    private val serverStarted = AtomicBoolean(false)
    private val streamActive = AtomicBoolean(false)

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedProvider: String? = null

    private val engineReleaseListener = {
        loadedModelId = null
        loadedProvider = null
    }

    override fun onCreate() {
        super.onCreate()
        executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "asr-server").apply { isDaemon = true }
        }
        // 与输入法共享同一个驻留协调器；服务端先启动时由服务端安装默认释放路径。
        residency = AsrEngineHost.residency(this, scheduler)
        AsrEngineHost.addReleaseListener(engineReleaseListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // 通知栏的「停止服务」：同步把设置里的开关写成关闭，避免设置页显示「已启用」而服务已经停止。
            val store = AppSettings(this)
            store.saveAsrServerSettings(store.loadAsrServerSettings().copy(enabled = false))
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }
        val settings = AppSettings(this).loadAsrServerSettings()
        if (!settings.enabled) {
            // 开关已被关掉：不再监听，也不要留在前台。
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }
        // 解析一次监听地址，通知与实际绑定共用同一个结果。
        val bind = AsrServerBind.resolve(settings, AsrServerBind.localInterfaces())
        startAsForeground(settings, bind)
        startServer(settings, bind)
        isRunning = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopServer()
        AsrEngineHost.removeReleaseListener(engineReleaseListener)
        residency?.release(AsrEngineHost.OWNER_SERVER)
        residency = null
        executor?.shutdown()
        executor = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---- AsrServerBackend ----

    override fun health(): AsrServerHealth {
        val settings = AppSettings(this).load()
        return AsrServerHealth(
            modelId = loadedModelId ?: settings.modelId,
            provider = loadedProvider ?: settings.provider,
        )
    }

    override fun transcribe(pcm: ShortArray): String = onExecutor {
        val residency = requireResidency()
        residency.acquire(AsrEngineHost.OWNER_SERVER)
        try {
            AsrEngineHost.serverBusy = true
            val engine = ensureEngine()
            val startedNanos = System.nanoTime()
            engine.reset()
            val segments = engine.acceptAudio(pcm) + engine.finish()
            val transcript = StringBuilder()
            segments.forEach { appendTranscript(transcript, it) }
            // 只记录时长与段数，不记录音频内容或转写文本。
            android.util.Log.i(
                TAG,
                "TRANSCRIBE done samples=${pcm.size} segments=${segments.size} " +
                    "elapsedMs=${(System.nanoTime() - startedNanos) / 1_000_000}",
            )
            transcript.toString()
        } finally {
            AsrEngineHost.serverBusy = false
            residency.release(AsrEngineHost.OWNER_SERVER)
        }
    }

    override fun openStream(): AsrServerStream? {
        if (!streamActive.compareAndSet(false, true)) return null
        return try {
            val currentResidency = requireResidency()
            currentResidency.acquire(AsrEngineHost.OWNER_SERVER)
            AsrEngineHost.serverBusy = true
            val engine = ensureEngine()
            engine.reset()
            StreamSession(engine)
        } catch (error: Throwable) {
            streamActive.set(false)
            throw error
        }
    }

    override fun closeStream(stream: AsrServerStream) {
        if (stream !is StreamSession) return
        streamActive.set(false)
        AsrEngineHost.serverBusy = false
        residency?.release(AsrEngineHost.OWNER_SERVER)
    }

    private inner class StreamSession(private val engine: SherpaAsrEngine) : AsrServerStream {
        override fun acceptAudio(samples: ShortArray): List<String> = onExecutor { engine.acceptAudio(samples) }

        override fun finish(): List<String> = onExecutor { engine.finish() }
    }

    // ---- 引擎管理 ----

    /**
     * 取一个可用引擎：设置没变且缓存命中就复用，否则按当前设置重建。
     * 引擎初始化失败时抛 [AsrEngineUnavailableException]，由服务端映射为 503。
     */
    private fun ensureEngine(): SherpaAsrEngine {
        val settings = AppSettings(this).load()
        val cache = AsrEngineHost.cache
        val entry = cache.get(settings.modelId)
        val cached = entry.value
        if (entry.state == RecognizerCache.State.READY && cached != null && entry.meta == settings) {
            loadedModelId = settings.modelId
            loadedProvider = cached.lastEffectiveProvider
            return cached
        }
        val startedNanos = System.nanoTime()
        val modelManager = ModelManager(this)
        val resolved = modelManager.resolve(settings.modelId)
        val punctuation = buildPunctuation(modelManager, settings)
        val built = SherpaAsrEngine(
            resolved,
            settings,
            punctuation,
            applicationInfo.nativeLibraryDir,
            assets,
        )
        try {
            built.init()
        } catch (error: Throwable) {
            cache.markMissing(entry, error.message ?: error.javaClass.simpleName)
            android.util.Log.e(TAG, "ENGINE_INIT_FAILED modelId=${settings.modelId}", error)
            throw AsrEngineUnavailableException(
                "引擎初始化失败：${error.message ?: error.javaClass.simpleName}",
                error,
            )
        }
        entry.meta = settings
        cache.markReady(entry, built, System.nanoTime() - startedNanos)
        loadedModelId = settings.modelId
        loadedProvider = built.lastEffectiveProvider
        android.util.Log.i(
            TAG,
            "ENGINE_READY modelId=${settings.modelId} loadMs=${(System.nanoTime() - startedNanos) / 1_000_000}",
        )
        return built
    }

    private fun buildPunctuation(modelManager: ModelManager, settings: AsrSettings): PunctuationProcessor? {
        val mode = settings.effectivePunctuationMode
        if (mode != PunctuationMode.AUTO && mode != PunctuationMode.SMART) return null
        return runCatching {
            val punctuationModel = modelManager.punctuationModel()
            PunctuationProcessor(
                punctuationModel.files.getValue("model"),
                punctuationModel.assetRoot?.let { assets },
            )
        }.onFailure {
            android.util.Log.w(TAG, "PUNCTUATION_UNAVAILABLE", it)
        }.getOrNull()
    }

    private fun requireResidency(): EngineResidency =
        residency ?: throw IllegalStateException("AsrServerService is not started")

    /** 把阻塞工作放到单线程执行器上串行执行；调用方（Ktor 协程）会等待结果。 */
    private fun <T> onExecutor(block: () -> T): T {
        val current = executor ?: throw IllegalStateException("AsrServerService is not started")
        try {
            return current.submit(Callable { block() }).get()
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        }
    }

    // ---- 服务生命周期 ----

    private fun startServer(settings: AsrServerSettings, bind: AsrServerBindResult) {
        if (!serverStarted.compareAndSet(false, true)) return
        val host = when (bind) {
            is AsrServerBindResult.Bound -> bind.host
            is AsrServerBindResult.Invalid -> {
                // 解析失败（地址不在本机接口上等）：不启动监听，原因由设置页展示。
                serverStarted.set(false)
                android.util.Log.w(TAG, "SERVER_BIND_FAILED reason=${bind.reason}")
                stopSelf()
                return
            }
        }
        val token = AppSettings(this).loadOrCreateAsrServerToken()
        val httpServer = AsrHttpServer(this, token)
        val started = httpServer.start(host, settings.port)
        try {
            started.start(wait = false)
            server = started
            android.util.Log.i(TAG, "SERVER_STARTED host=$host port=${settings.port}")
        } catch (error: Exception) {
            serverStarted.set(false)
            android.util.Log.e(TAG, "SERVER_START_FAILED port=${settings.port}", error)
            runCatching { started.stop(0L, 0L) }
            stopSelf()
        }
    }

    private fun stopServer() {
        if (!serverStarted.compareAndSet(true, false)) return
        val current = server
        server = null
        runCatching { current?.stop(0L, 500L) }
        // 服务停止时释放共享引擎；输入法仍持有占用时留给输入法处理。
        val currentResidency = residency
        if (currentResidency != null && !currentResidency.holdsOwner(AsrEngineHost.OWNER_IME)) {
            releaseEnginesAndPurge()
        }
        loadedModelId = null
        loadedProvider = null
    }

    /**
     * 在执行器线程上释放共享缓存里的全部引擎，并在确实释放了引擎时归还一次本地内存。
     * 整条释放路径只调用一次 [NativeHeapRelease.release]，不按引擎个数重复调用；
     * 释放数量为 0 时不归还。日志语义与输入法路径的 RESIDENCY_RELEASE 一致。
     */
    private fun releaseEnginesAndPurge() {
        val current = executor ?: return
        current.execute {
            val result = AsrServerRelease.releaseAndPurge(
                cache = AsrEngineHost.cache,
                releaser = { it.release() },
                purge = { NativeHeapRelease.release() },
            ) ?: return@execute
            // 共享缓存被释放，通知使用方（输入法）清掉持有的引擎引用。
            AsrEngineHost.notifyReleaseListeners()
            android.util.Log.i(
                TAG,
                "ASR_SERVER_RELEASE releasedEngines=${result.releasedEngines} " +
                    "purgeMode=${result.purgeMode} purgeMs=${result.purgeMs}",
            )
        }
    }

    private fun startAsForeground(settings: AsrServerSettings, bind: AsrServerBindResult) {
        ensureChannel()
        val notification = buildNotification(settings, bind)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, 0)
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.asr_server_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification(settings: AsrServerSettings, bind: AsrServerBindResult): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, SettingsActivity::class.java),
            flags,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AsrServerService::class.java).setAction(ACTION_STOP),
            flags,
        )
        // 显示的地址与实际绑定一致；解析失败的通知只是 startForegroundService 的瞬时占位，随后立即 stopSelf。
        val host = (bind as? AsrServerBindResult.Bound)?.displayHost ?: AsrServerBind.DEFAULT_HOST
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.asr_server_notification_title))
            .setContentText(getString(R.string.asr_server_notification_text, host, settings.port))
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.asr_server_stop_action), stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val TAG = "AsrServerService"
        private const val CHANNEL_ID = "asr_server"
        private const val NOTIFICATION_ID = 0x4153
        const val ACTION_STOP = "io.github.sterramind.voxstroke.action.STOP_ASR_SERVER"

        /** 服务是否正在运行；输入法销毁时据此判断引擎缓存归谁管。 */
        @Volatile
        var isRunning: Boolean = false
            private set

        /** 打开开关后调用：启动前台服务并监听端口。 */
        fun start(context: Context) {
            val intent = Intent(context, AsrServerService::class.java)
            context.startForegroundService(intent)
        }

        /** 关闭开关或改端口后调用：先停服务，需要时再重新启动。 */
        fun stop(context: Context) {
            context.stopService(Intent(context, AsrServerService::class.java))
        }

        /** 端口或开关变化后调用：重启服务以应用新设置。 */
        fun restart(context: Context) {
            stop(context)
            start(context)
        }
    }
}

/** 本机网络接口的 IPv4 快照，用于监听地址解析与设置页的「本机地址」列表。 */
internal data class AsrServerInterface(val name: String, val addresses: List<String>)

/** 监听地址解析失败的具体原因，设置页据此显示提示。 */
internal enum class AsrServerBindError {
    /** 「指定地址」模式下没有填写地址。 */
    EMPTY_HOST,

    /** 填写的地址不是合法的 IPv4 地址。 */
    INVALID_FORMAT,

    /** 填写的地址不在本机任何网络接口上。 */
    NOT_ON_INTERFACE,
}

/** 监听地址解析结果：[Bound] 携带实际绑定的地址，[Invalid] 表示服务不应按该设置启动。 */
internal sealed interface AsrServerBindResult {
    /** host 为实际绑定地址；displayHost 为设置页与通知显示的地址（0.0.0.0 时显示本机可达地址）。 */
    data class Bound(val host: String, val displayHost: String) : AsrServerBindResult

    /** 服务不应启动；reason 供设置页显示原因。 */
    data class Invalid(val reason: AsrServerBindError) : AsrServerBindResult
}

/**
 * 监听地址解析（openspec asr-server-bind-address）：按设置从接口快照解析实际绑定地址。
 * 纯函数，接口列表由调用方注入，便于单测覆盖各种网络环境。
 */
internal object AsrServerBind {
    const val DEFAULT_HOST = "0.0.0.0"
    const val TAILSCALE_INTERFACE = "tailscale0"

    fun resolve(settings: AsrServerSettings, interfaces: List<AsrServerInterface>): AsrServerBindResult =
        when (settings.bindMode) {
            AsrServerBindMode.AUTO ->
                tailscaleAddress(interfaces)?.let { AsrServerBindResult.Bound(it, it) }
                    ?: AsrServerBindResult.Bound(DEFAULT_HOST, reachableAddress(interfaces) ?: DEFAULT_HOST)
            AsrServerBindMode.ALL ->
                AsrServerBindResult.Bound(DEFAULT_HOST, reachableAddress(interfaces) ?: DEFAULT_HOST)
            AsrServerBindMode.CUSTOM -> resolveCustom(settings.bindHost.trim(), interfaces)
        }

    private fun resolveCustom(host: String, interfaces: List<AsrServerInterface>): AsrServerBindResult = when {
        host.isEmpty() -> AsrServerBindResult.Invalid(AsrServerBindError.EMPTY_HOST)
        !isValidIpv4(host) -> AsrServerBindResult.Invalid(AsrServerBindError.INVALID_FORMAT)
        interfaces.none { host in it.addresses } ->
            AsrServerBindResult.Invalid(AsrServerBindError.NOT_ON_INTERFACE)
        else -> AsrServerBindResult.Bound(host, host)
    }

    /** tailscale0 接口的 IPv4 地址；没有该接口或地址时返回 null。 */
    fun tailscaleAddress(interfaces: List<AsrServerInterface>): String? =
        interfaces.firstOrNull { it.name == TAILSCALE_INTERFACE }
            ?.addresses?.firstOrNull { !it.startsWith("127.") }

    /**
     * 0.0.0.0 绑定时显示的第一个可达地址（跳过回环与链路本地），便于客户端填写；没有则显示 0.0.0.0。
     */
    private fun reachableAddress(interfaces: List<AsrServerInterface>): String? =
        interfaces.asSequence()
            .flatMap { it.addresses.asSequence() }
            .firstOrNull { !it.startsWith("127.") && !it.startsWith("169.254.") }

    /** 校验 IPv4：四段、每段最多三位数字、无前导零、每段不超过 255。 */
    fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                (part.length == 1 || part[0] != '0') && part.toInt() <= 255
        }
    }

    /** 枚举本机已启用接口的 IPv4 地址快照；枚举失败时返回空列表。 */
    fun localInterfaces(): List<AsrServerInterface> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp }
            .map { nic ->
                AsrServerInterface(
                    name = nic.name,
                    addresses = nic.inetAddresses.asSequence()
                        .filterIsInstance<Inet4Address>()
                        .filter { !it.isAnyLocalAddress }
                        .mapNotNull { it.hostAddress?.takeIf(String::isNotEmpty) }
                        .distinct()
                        .toList(),
                )
            }
            .filter { it.addresses.isNotEmpty() }
    }.getOrDefault(emptyList())
}
