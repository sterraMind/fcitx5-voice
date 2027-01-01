package io.github.sterramind.voxstroke

import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL

/**
 * 远程语音服务的转写客户端（openspec remote-asr-service）。
 *
 * 把录音编码为 WAV（PCM16、16 kHz、单声道）后以 multipart/form-data 字段 `file`
 * 发送到 `{base}/v1/audio/transcriptions`，解析响应 JSON 的 `text`。
 * 协议与本机 ASR HTTP 服务端（AsrHttpServer.kt）及 OpenAI 转写接口一致。
 *
 * 音频只在内存中处理；日志只含字节数、状态码与耗时，不含音频内容与转写文本。
 */
internal class RemoteAsrClient(
    baseUrl: String,
    token: String,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {
    val endpoint: URL = buildTranscriptionEndpoint(baseUrl)

    /** 非空令牌：请求附 Authorization: Bearer。 */
    private val bearerToken: String = token.trim()

    /**
     * 上传一段 WAV 音频并返回转写文本。
     * 失败抛 [RemoteAsrException]，[RemoteAsrException.reason] 用于日志与状态行。
     */
    fun transcribe(wavBytes: ByteArray): String {
        if (wavBytes.size > MAX_AUDIO_BYTES) {
            throw RemoteAsrException(RemoteAsrFailure.AUDIO_TOO_LARGE)
        }
        val boundary = "voxstroke-remote-asr-" + generateBoundary()
        val body = buildMultipartBody(wavBytes, boundary)
        val startedAtNanos = System.nanoTime()
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setFixedLengthStreamingMode(body.size)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
            if (bearerToken.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        try {
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val responseBody = readBody(connection, code)
            if (code !in 200..299) {
                throw RemoteAsrException(reasonForHttp(code), httpCode = code)
            }
            val text = parseTranscriptionResponse(responseBody)
            return text
        } catch (error: RemoteAsrException) {
            throw error
        } catch (error: java.net.SocketTimeoutException) {
            throw RemoteAsrException(RemoteAsrFailure.TIMEOUT, error)
        } catch (error: IOException) {
            throw RemoteAsrException(RemoteAsrFailure.NETWORK_ERROR, error)
        } finally {
            connection.disconnect()
        }
    }

    /** 读取响应体：2xx 走输入流，错误码走错误流（含 401/413 的 JSON 错误说明）。 */
    private fun readBody(connection: HttpURLConnection, code: Int): String = try {
        if (code in 200..299) {
            connection.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        } else {
            connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
    } catch (error: IOException) {
        // 错误流读取失败时按空响应处理；成功码下的读取失败作为网络错误向上抛。
        if (code in 200..299) throw error else ""
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000

        /** 单次请求音频（编码后的 WAV）上限：10 MB。 */
        const val MAX_AUDIO_BYTES = 10 * 1024 * 1024

        /** multipart 边界随机段的十六进制长度。 */
        private const val BOUNDARY_HEX_LENGTH = 24

        /** 由 base URL 构造转写端点；非法地址抛 [RemoteAsrException]。 */
        internal fun buildTranscriptionEndpoint(baseUrl: String): URL {
            val trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) throw RemoteAsrException(RemoteAsrFailure.INVALID_URL)
            val normalized = if (trimmed.endsWith("/v1/audio/transcriptions")) {
                trimmed
            } else {
                "$trimmed/v1/audio/transcriptions"
            }
            val url = try {
                URL(normalized)
            } catch (error: MalformedURLException) {
                throw RemoteAsrException(RemoteAsrFailure.INVALID_URL, error)
            }
            val protocol = url.protocol?.lowercase()
            if (protocol != "http" && protocol != "https") {
                throw RemoteAsrException(RemoteAsrFailure.INVALID_URL)
            }
            return url
        }

        /**
         * 构造 multipart 请求体：单个 `file` part，文件名 audio.wav，类型 audio/wav。
         * 提取为纯函数便于 JVM 单测直接断言边界与头部。
         */
        internal fun buildMultipartBody(wavBytes: ByteArray, boundary: String): ByteArray {
            val head = (
                "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n" +
                    "Content-Type: audio/wav\r\n" +
                    "Content-Transfer-Encoding: binary\r\n" +
                    "\r\n"
                ).toByteArray(Charsets.UTF_8)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val body = ByteArray(head.size + wavBytes.size + tail.size)
            head.copyInto(body, 0)
            wavBytes.copyInto(body, head.size)
            tail.copyInto(body, head.size + wavBytes.size)
            return body
        }

        /** 解析 `{"text": "..."}`；缺字段、非 JSON、非字符串都视为响应格式错误。 */
        internal fun parseTranscriptionResponse(payload: String): String {
            val parsed = try {
                Json.parse(payload)
            } catch (error: Json.ParseException) {
                throw RemoteAsrException(RemoteAsrFailure.INVALID_RESPONSE, error)
            }
            val text = (parsed as? Map<*, *>)?.get("text")
            if (text !is String) throw RemoteAsrException(RemoteAsrFailure.INVALID_RESPONSE)
            return text
        }

        /** HTTP 状态码 → 失败原因（design.md 决策 4 的映射表）。 */
        internal fun reasonForHttp(code: Int): RemoteAsrFailure = when (code) {
            401, 403 -> RemoteAsrFailure.AUTH_REJECTED
            413, 415 -> RemoteAsrFailure.SERVER_REJECTED
            400 -> RemoteAsrFailure.BAD_REQUEST
            in 500..599 -> RemoteAsrFailure.SERVER_ERROR
            else -> RemoteAsrFailure.SERVER_REJECTED
        }

        private fun generateBoundary(): String {
            val bytes = ByteArray(BOUNDARY_HEX_LENGTH / 2)
            java.security.SecureRandom().nextBytes(bytes)
            return bytes.joinToString(separator = "") { "%02x".format(it) }
        }
    }
}

/** 远程识别失败原因；与日志 `REMOTE_ASR_FAILED reason=<code>` 一致。 */
internal enum class RemoteAsrFailure(val code: String) {
    AUTH_REJECTED("auth_rejected"),
    SERVER_REJECTED("server_rejected"),
    BAD_REQUEST("bad_request"),
    SERVER_ERROR("server_error"),
    TIMEOUT("timeout"),
    NETWORK_ERROR("network_error"),
    INVALID_URL("invalid_url"),
    INVALID_RESPONSE("invalid_response"),
    AUDIO_TOO_LARGE("audio_too_large"),
    EMPTY_AUDIO("empty_audio"),
}

/** 远程识别失败异常；[reason] 用于状态行与日志，message 不含音频与文本内容。 */
internal class RemoteAsrException(
    val reason: RemoteAsrFailure,
    cause: Throwable? = null,
    val httpCode: Int? = null,
) : Exception(reason.code, cause)

/**
 * 远程模式的录音累积缓冲：分块数组避免整段复制，只增不写文件。
 * 超过 [maxSamples] 后停止累积并置 [overflow]，停止时按 audio_too_large 拒绝发送。
 */
internal class RemoteAudioBuffer(private val maxSamples: Int) {
    private val chunks = ArrayList<ShortArray>()
    private var total = 0
    private var overflow = false

    @Synchronized
    fun append(samples: ShortArray) {
        if (overflow) return
        if (total + samples.size > maxSamples) {
            overflow = true
            chunks.clear()
            total = 0
            return
        }
        chunks.add(samples)
        total += samples.size
    }

    @Synchronized
    fun clear() {
        chunks.clear()
        total = 0
        overflow = false
    }

    /** 是否已超过单次请求的样本上限；溢出后缓冲内容被清空。 */
    @Synchronized
    fun isOverflowed(): Boolean = overflow

    /** 合并为单个样本数组；溢出状态返回 null 并清空。 */
    @Synchronized
    fun takeIfComplete(): ShortArray? {
        if (overflow || total == 0) {
            clear()
            return null
        }
        val merged = ShortArray(total)
        var offset = 0
        chunks.forEach { chunk ->
            chunk.copyInto(merged, offset)
            offset += chunk.size
        }
        clear()
        return merged
    }

    companion object {
        /** RIFF/WAVE 头大小；把字节上限换算成 PCM16 单声道的样本上限时用。 */
        private const val WAV_HEADER_BYTES = 44

        /** 单次请求的字节上限 → 样本上限（16-bit 单声道，每样本 2 字节）。 */
        fun maxSamplesForWavLimit(limitBytes: Int): Int = (limitBytes - WAV_HEADER_BYTES) / 2
    }
}
