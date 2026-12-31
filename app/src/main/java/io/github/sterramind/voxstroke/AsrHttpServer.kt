package io.github.sterramind.voxstroke

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** 本地 ASR 服务默认监听端口（openspec phone-asr-http-server，design.md 决策 6）。 */
internal const val ASR_SERVER_DEFAULT_PORT = 8765

/** 请求体上限 50MB（design.md 决策 2）。 */
internal const val ASR_SERVER_MAX_BODY_BYTES: Long = 50L * 1024L * 1024L

/** 单次流式会话的音频总时长上限，单位秒（design.md 决策 3）。 */
internal const val ASR_SERVER_MAX_STREAM_SECONDS = 600

/** 流式会话的挂钟上限，比音频时长上限多留 60 秒余量，防止客户端只连不发。 */
private const val STREAM_WALL_CLOCK_GRACE_MILLIS = 60_000L

internal data class AsrServerHealth(val modelId: String, val provider: String)

/** 服务端对识别后端的抽象；生产实现由 [AsrServerService] 提供，单元测试注入假实现。 */
internal interface AsrServerBackend {
    fun health(): AsrServerHealth

    /** 阻塞式识别一段 16kHz 单声道 PCM16；失败时抛出异常。 */
    fun transcribe(pcm: ShortArray): String

    /** 开启一个流式会话；已有会话进行中时返回 null。 */
    fun openStream(): AsrServerStream?

    /** 结束并释放 [stream]。 */
    fun closeStream(stream: AsrServerStream)
}

internal interface AsrServerStream {
    /** 追加一段 PCM16 采样，返回本次新增的完整识别段文本。 */
    fun acceptAudio(samples: ShortArray): List<String>

    /** 输入结束：冲刷剩余音频并返回剩余文本段。 */
    fun finish(): List<String>
}

/** 引擎不可用（初始化失败、模型缺失）；服务端映射为 503。 */
internal class AsrEngineUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

private class PayloadTooLargeException : Exception()
private class MissingFilePartException : Exception()

private enum class StreamCommand { END }

/**
 * 本地 ASR HTTP 服务（openspec phone-asr-http-server，design.md 决策 1/2/3/5）。
 *
 * 纯 JVM 实现：不依赖 Android API，识别后端通过 [AsrServerBackend] 注入，
 * 单元测试可以用假识别器覆盖路由、鉴权、multipart 与 WebSocket 协议。
 */
internal class AsrHttpServer(
    private val backend: AsrServerBackend,
    private val token: String,
    private val maxBodyBytes: Long = ASR_SERVER_MAX_BODY_BYTES,
    private val maxStreamSeconds: Int = ASR_SERVER_MAX_STREAM_SECONDS,
) {
    init {
        require(token.isNotBlank()) { "token must not be blank" }
    }

    /** 识别任务串行锁：HTTP 转写与流式会话共用，同一时间只运行一个解码任务。 */
    private val decodeLock = Mutex()

    /** 流式会话占位：同一时间只允许一个流式会话，第二个连接收到 busy 后以 1013 关闭。 */
    private val streamingActive = AtomicBoolean(false)

    fun start(host: String, port: Int): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> =
        embeddedServer(CIO, port = port, host = host) { module() }

    fun Application.module() {
        install(WebSockets)
        // 鉴权放在路由解析之前：WebSocket 升级与 HTTP 请求都先经过这里，401 在升级前返回。
        intercept(ApplicationCallPipeline.Plugins) {
            val path = call.request.path()
            val guarded = path == "/v1" || path.startsWith("/v1/")
            if (guarded && !call.isAuthorized()) {
                call.respondUnauthorized()
                finish()
            }
        }
        routing {
            get("/health") { call.handleHealth() }
            post("/v1/audio/transcriptions") { call.handleTranscription() }
            webSocket("/v1/audio/stream") { handleStream() }
        }
    }

    // ---- 路由处理 ----

    private suspend fun ApplicationCall.handleHealth() {
        val health = try {
            withContext(Dispatchers.IO) { backend.health() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            respondError(HttpStatusCode.InternalServerError, "engine_unavailable", error.message ?: "health check failed")
            return
        }
        respondJson(
            jsonObject(
                "status" to "ok",
                "model" to health.modelId,
                "provider" to health.provider,
            ),
        )
    }

    private suspend fun ApplicationCall.handleTranscription() {
        val declaredLength = request.header(HttpHeaders.ContentLength)?.toLongOrNull()
        if (declaredLength != null && declaredLength > maxBodyBytes) {
            respondError(
                HttpStatusCode.PayloadTooLarge,
                "payload_too_large",
                "request body exceeds $maxBodyBytes bytes",
            )
            return
        }
        val contentType = request.contentType()
        val wavBytes: ByteArray = try {
            when {
                contentType.match(ContentType.MultiPart.FormData) -> receiveMultipartWav(maxBodyBytes)
                contentType.isWavAudio() -> receiveChannel().readBytesLimited(maxBodyBytes)
                else -> {
                    respondError(
                        HttpStatusCode.UnsupportedMediaType,
                        "unsupported_media_type",
                        "expected multipart/form-data with a `file` part or a raw audio/wav body",
                    )
                    return
                }
            }
        } catch (error: PayloadTooLargeException) {
            respondError(
                HttpStatusCode.PayloadTooLarge,
                "payload_too_large",
                "request body exceeds $maxBodyBytes bytes",
            )
            return
        } catch (error: MissingFilePartException) {
            respondError(
                HttpStatusCode.BadRequest,
                "missing_file",
                "multipart body must contain a `file` part",
            )
            return
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            respondError(HttpStatusCode.BadRequest, "invalid_body", "failed to read request body")
            return
        }

        val samples: ShortArray = try {
            PcmWav.fromWav(wavBytes)
        } catch (error: IllegalArgumentException) {
            respondError(HttpStatusCode.BadRequest, "invalid_audio", error.message ?: "not a valid 16-bit PCM WAV")
            return
        }
        if (samples.isEmpty()) {
            respondError(HttpStatusCode.BadRequest, "invalid_audio", "audio contains no samples")
            return
        }

        val text: String = try {
            decodeLock.withLock { withContext(Dispatchers.IO) { backend.transcribe(samples) } }
        } catch (error: AsrEngineUnavailableException) {
            respondError(
                HttpStatusCode.ServiceUnavailable,
                "engine_unavailable",
                error.message ?: "engine is not available",
            )
            return
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            respondError(HttpStatusCode.InternalServerError, "transcription_failed", error.message ?: "transcription failed")
            return
        }
        // 日志不输出转写文本；这里只回给调用方。
        respondJson(jsonObject("text" to text))
    }

    private suspend fun DefaultWebSocketServerSession.handleStream() {
        if (!streamingActive.compareAndSet(false, true)) {
            sendError("busy", "another streaming session is already active")
            close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "busy"))
            return
        }
        try {
            decodeLock.withLock {
                val stream: AsrServerStream? = try {
                    withContext(Dispatchers.IO) { backend.openStream() }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    sendError("engine_unavailable", error.message ?: "failed to open stream")
                    close(CloseReason(CloseReason.Codes.INTERNAL_ERROR, "engine_unavailable"))
                    return@withLock
                }
                if (stream == null) {
                    sendError("busy", "another streaming session is already active")
                    close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "busy"))
                    return@withLock
                }
                try {
                    runStreamSession(stream)
                } finally {
                    withContext(Dispatchers.IO) { backend.closeStream(stream) }
                }
            }
        } finally {
            streamingActive.set(false)
        }
    }

    private suspend fun DefaultWebSocketServerSession.runStreamSession(stream: AsrServerStream) {
        val maxSamples = maxStreamSeconds * PcmWav.TARGET_SAMPLE_RATE
        val wallClockMillis = maxStreamSeconds.toLong() * 1_000L + STREAM_WALL_CLOCK_GRACE_MILLIS
        var pendingByte = -1
        var totalSamples = 0
        val transcript = StringBuilder()

        val finished = withTimeoutOrNull(wallClockMillis) {
            while (true) {
                val frame = incoming.receiveCatching().getOrNull() ?: return@withTimeoutOrNull true
                when (frame) {
                    is Frame.Binary -> {
                        val data = frame.data
                        if (data.isEmpty()) continue
                        val combined: ByteArray
                        if (pendingByte >= 0) {
                            combined = ByteArray(data.size + 1)
                            combined[0] = pendingByte.toByte()
                            System.arraycopy(data, 0, combined, 1, data.size)
                            pendingByte = -1
                        } else {
                            combined = data
                        }
                        val sampleCount = combined.size / 2
                        if (combined.size % 2 == 1) {
                            pendingByte = combined[combined.size - 1].toInt() and 0xFF
                        }
                        if (sampleCount == 0) continue
                        val samples = ShortArray(sampleCount) { index ->
                            val low = combined[index * 2].toInt() and 0xFF
                            val high = combined[index * 2 + 1].toInt() shl 8
                            (low or high).toShort()
                        }
                        totalSamples += sampleCount
                        if (totalSamples > maxSamples) {
                            sendError("too_long", "stream exceeds $maxStreamSeconds seconds of audio")
                            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "too_long"))
                            return@withTimeoutOrNull true
                        }
                        val segments = try {
                            withContext(Dispatchers.IO) { stream.acceptAudio(samples) }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            sendError("transcription_failed", error.message ?: "transcription failed")
                            close(CloseReason(CloseReason.Codes.INTERNAL_ERROR, "transcription_failed"))
                            return@withTimeoutOrNull true
                        }
                        for (segment in segments) {
                            appendTranscript(transcript, segment)
                            sendPartial(transcript.toString())
                        }
                    }

                    is Frame.Text -> {
                        when (parseStreamCommand(frame.readText())) {
                            StreamCommand.END -> {
                                if (pendingByte >= 0) {
                                    sendError("invalid_audio", "stream ends with an incomplete 16-bit sample")
                                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "invalid_audio"))
                                    return@withTimeoutOrNull true
                                }
                                val tail = try {
                                    withContext(Dispatchers.IO) { stream.finish() }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Throwable) {
                                    sendError("transcription_failed", error.message ?: "transcription failed")
                                    close(CloseReason(CloseReason.Codes.INTERNAL_ERROR, "transcription_failed"))
                                    return@withTimeoutOrNull true
                                }
                                for (segment in tail) {
                                    appendTranscript(transcript, segment)
                                }
                                sendFinal(transcript.toString())
                                close(CloseReason(CloseReason.Codes.NORMAL, "done"))
                                return@withTimeoutOrNull true
                            }

                            null -> {
                                sendError("invalid_message", "expected {\"type\":\"end\"}")
                                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "invalid_message"))
                                return@withTimeoutOrNull true
                            }
                        }
                    }

                    is Frame.Close -> return@withTimeoutOrNull true

                    else -> Unit
                }
            }
        }
        if (finished == null) {
            sendError("too_long", "stream exceeded the wall-clock limit")
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "too_long"))
        }
    }

    // ---- 协议辅助 ----

    private suspend fun ApplicationCall.receiveMultipartWav(limit: Long): ByteArray {
        var fileBytes: ByteArray? = null
        var formFieldBytes: ByteArray? = null
        val multipart = receiveMultipart(formFieldLimit = limit)
        while (true) {
            val part = multipart.readPart() ?: break
            try {
                when (part) {
                    is PartData.FileItem -> {
                        if (part.name == "file") {
                            fileBytes = part.provider().readBytesLimited(limit)
                        }
                    }

                    is PartData.FormItem -> {
                        if (part.name == "file" && formFieldBytes == null) {
                            formFieldBytes = part.value.toByteArray(Charsets.UTF_8)
                        }
                    }

                    else -> Unit
                }
            } finally {
                part.release()
            }
        }
        return fileBytes
            ?: formFieldBytes?.takeIf { it.isNotEmpty() }
            ?: throw MissingFilePartException()
    }

    private fun ApplicationCall.isAuthorized(): Boolean {
        val header = request.headers[HttpHeaders.Authorization] ?: return false
        if (!header.startsWith(BEARER_PREFIX, ignoreCase = true)) return false
        val supplied = header.substring(BEARER_PREFIX.length).trim()
        if (supplied.isEmpty()) return false
        return MessageDigest.isEqual(supplied.toByteArray(Charsets.UTF_8), token.toByteArray(Charsets.UTF_8))
    }

    private suspend fun ApplicationCall.respondUnauthorized() {
        response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer")
        respondError(HttpStatusCode.Unauthorized, "unauthorized", "missing or invalid bearer token")
    }

    private suspend fun ApplicationCall.respondError(status: HttpStatusCode, code: String, message: String) {
        respondJson(jsonObject("error" to code, "message" to message), status)
    }

    private suspend fun ApplicationCall.respondJson(payload: Map<String, Any?>, status: HttpStatusCode = HttpStatusCode.OK) {
        respondText(Json.stringify(payload), ContentType.Application.Json, status)
    }

    private suspend fun DefaultWebSocketServerSession.sendError(code: String, message: String) {
        sendJson(jsonObject("type" to "error", "code" to code, "message" to message))
    }

    private suspend fun DefaultWebSocketServerSession.sendPartial(text: String) {
        sendJson(jsonObject("type" to "partial", "text" to text))
    }

    private suspend fun DefaultWebSocketServerSession.sendFinal(text: String) {
        sendJson(jsonObject("type" to "final", "text" to text))
    }

    private suspend fun DefaultWebSocketServerSession.sendJson(payload: Map<String, Any?>) {
        send(Frame.Text(Json.stringify(payload)))
    }

    private companion object {
        const val BEARER_PREFIX = "Bearer "

        val WAV_SUBTYPES = setOf("wav", "x-wav", "wave", "vnd.wave")

        fun ContentType.isWavAudio(): Boolean =
            contentType.equals("audio", ignoreCase = true) && contentSubtype.lowercase() in WAV_SUBTYPES

        fun parseStreamCommand(text: String): StreamCommand? {
            val parsed = try {
                Json.parse(text)
            } catch (error: IllegalArgumentException) {
                return null
            }
            val type = (parsed as? Map<*, *>)?.get("type") as? String ?: return null
            return when (type) {
                "end" -> StreamCommand.END
                else -> null
            }
        }
    }
}

/**
 * 拼接流式转写的累计文本：中日韩字符之间直接相连，其余情况用一个空格分隔。
 */
internal fun appendTranscript(transcript: StringBuilder, segment: String): Unit {
    if (segment.isEmpty()) return
    if (transcript.isEmpty()) {
        transcript.append(segment)
        return
    }
    val previousLast = transcript.last()
    val nextFirst = segment.first()
    if (!isCjkChar(previousLast) && !isCjkChar(nextFirst)) {
        transcript.append(' ')
    }
    transcript.append(segment)
}

private fun isCjkChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x2E80..0x9FFF ||
        code in 0xF900..0xFAFF ||
        code in 0xFF00..0xFFEF ||
        code in 0x3000..0x303F
}

/** 带大小上限的读取：超过 [limit] 时抛出 [PayloadTooLargeException]。 */
private suspend fun ByteReadChannel.readBytesLimited(limit: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = readAvailable(buffer, 0, buffer.size)
        if (read == -1) break
        if (read == 0) continue
        if (out.size().toLong() + read > limit) throw PayloadTooLargeException()
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** 构造本地 ASR 服务用的 Bearer token：32 字节随机数的十六进制串。 */
internal fun generateAsrServerToken(): String {
    val bytes = ByteArray(32)
    java.security.SecureRandom().nextBytes(bytes)
    return bytes.joinToString(separator = "") { "%02x".format(it) }
}
