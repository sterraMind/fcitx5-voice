package io.github.sterramind.voxstroke

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

/**
 * 远程语音服务客户端（openspec remote-asr-service）单元测试。
 * 用 JDK 自带的 com.sun.net.httpserver.HttpServer 模拟 OpenAI 兼容转写服务，
 * 覆盖请求构造、响应解析、HTTP 错误映射、超时与音频上限。
 */
class RemoteAsrClientTest {
    private var server: HttpServer? = null

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
    }

    private fun startServer(
        handler: (HttpExchange) -> Unit,
    ): String {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/v1/audio/transcriptions") { exchange -> handler(exchange) }
        http.start()
        server = http
        return "http://127.0.0.1:${http.address.port}"
    }

    // ---------- 请求构造（路径、multipart、Bearer 头、WAV 内容） ----------

    @Test
    fun sendsMultipartWavWithBearerTokenToTranscriptionEndpoint() {
        val requests = AtomicReference<HttpExchange>(null)
        val requestBody = AtomicReference<ByteArray>(null)
        val base = startServer { exchange ->
            requests.set(exchange)
            requestBody.set(exchange.requestBody.readBytes())
            respond(exchange, 200, """{"text":"你好世界"}""")
        }
        val samples = shortArrayOf(0, 257, -257, 32767, -32768)
        val wav = PcmWav.encodeWav(samples)

        val text = RemoteAsrClient(base, "secret-token").transcribe(wav)

        assertEquals("你好世界", text)
        val exchange = assertNotNull(requests.get())
        assertEquals("/v1/audio/transcriptions", exchange.requestURI.path)
        assertEquals("POST", exchange.requestMethod.uppercase())
        assertEquals("Bearer secret-token", exchange.requestHeaders.getFirst("Authorization"))
        val contentType = assertNotNull(exchange.requestHeaders.getFirst("Content-Type"))
        assertTrue(contentType.startsWith("multipart/form-data; boundary="))
        val body = requestBody.get()
        val bodyText = String(body, StandardCharsets.ISO_8859_1)
        val boundary = contentType.removePrefix("multipart/form-data; boundary=")
        assertTrue(bodyText.contains("--$boundary\r\n"))
        assertTrue(bodyText.contains("Content-Disposition: form-data; name=\"file\""))
        assertTrue(bodyText.contains("filename=\"audio.wav\""))
        assertTrue(bodyText.contains("Content-Type: audio/wav"))
        // WAV 字节必须逐字节包含在 multipart 体内。
        val wavText = String(wav, StandardCharsets.ISO_8859_1)
        assertTrue(bodyText.contains(wavText))
        assertTrue(bodyText.endsWith("--$boundary--\r\n"))
    }

    @Test
    fun omitsAuthorizationHeaderWhenTokenBlank() {
        val authorization = AtomicReference<String>(null)
        val base = startServer { exchange ->
            authorization.set(exchange.requestHeaders.getFirst("Authorization"))
            respond(exchange, 200, """{"text":"ok"}""")
        }

        val text = RemoteAsrClient(base, "   ").transcribe(PcmWav.encodeWav(shortArrayOf(1)))

        assertEquals("ok", text)
        assertNull(authorization.get())
    }

    @Test
    fun appendsTranscriptionsPathToPlainBaseUrl() {
        val path = AtomicReference<String>(null)
        val base = startServer { exchange ->
            path.set(exchange.requestURI.path)
            respond(exchange, 200, """{"text":"ok"}""")
        }

        RemoteAsrClient(base, "").transcribe(PcmWav.encodeWav(shortArrayOf(1)))

        assertEquals("/v1/audio/transcriptions", path.get())
    }

    // ---------- 响应解析 ----------

    @Test
    fun parsesTextFromValidJsonResponse() {
        assertEquals("你好", RemoteAsrClient.parseTranscriptionResponse("""{"text":"你好"}"""))
    }

    @Test
    fun missingTextFieldMapsToInvalidResponse() {
        assertInvalidResponse("""{"result":"你好"}""")
    }

    @Test
    fun nonTextFieldMapsToInvalidResponse() {
        assertInvalidResponse("""{"text":123}""")
        assertInvalidResponse("""{"text":null}""")
    }

    @Test
    fun nonJsonBodyMapsToInvalidResponse() {
        assertInvalidResponse("<html>gateway error</html>")
        assertInvalidResponse("")
    }

    private fun assertInvalidResponse(payload: String) {
        try {
            RemoteAsrClient.parseTranscriptionResponse(payload)
            fail("expected RemoteAsrException for: $payload")
        } catch (expected: RemoteAsrException) {
            assertEquals(RemoteAsrFailure.INVALID_RESPONSE, expected.reason)
        }
    }

    // ---------- HTTP 错误映射 ----------

    @Test
    fun mapsUnauthorizedToAuthRejected() {
        val failure = transcribeExpectingFailure(baseServerWithStatus(401, """{"error":"unauthorized"}"""))

        assertEquals(RemoteAsrFailure.AUTH_REJECTED, failure.reason)
        assertEquals(401, failure.httpCode)
    }

    @Test
    fun mapsForbiddenToAuthRejected() {
        val failure = transcribeExpectingFailure(baseServerWithStatus(403, "{}"))

        assertEquals(RemoteAsrFailure.AUTH_REJECTED, failure.reason)
    }

    @Test
    fun mapsTooLargeAndUnsupportedMediaToServerRejected() {
        assertEquals(
            RemoteAsrFailure.SERVER_REJECTED,
            transcribeExpectingFailure(baseServerWithStatus(413, "{}")).reason,
        )
        assertEquals(
            RemoteAsrFailure.SERVER_REJECTED,
            transcribeExpectingFailure(baseServerWithStatus(415, "{}")).reason,
        )
    }

    @Test
    fun mapsServerErrorToServerError() {
        val failure = transcribeExpectingFailure(baseServerWithStatus(500, """{"error":"transcription_failed"}"""))

        assertEquals(RemoteAsrFailure.SERVER_ERROR, failure.reason)
        assertEquals(500, failure.httpCode)
    }

    @Test
    fun mapsBadRateLimitStatusesToServerRejected() {
        assertEquals(
            RemoteAsrFailure.SERVER_REJECTED,
            transcribeExpectingFailure(baseServerWithStatus(404, "{}")).reason,
        )
    }

    // ---------- 超时与音频上限 ----------

    @Test
    fun mapsReadTimeoutToTimeout() {
        val base = startServer { exchange ->
            Thread.sleep(1_500)
            respond(exchange, 200, """{"text":"late"}""")
        }

        try {
            RemoteAsrClient(base, "", timeoutMs = 300).transcribe(PcmWav.encodeWav(shortArrayOf(1)))
            fail("expected RemoteAsrException TIMEOUT")
        } catch (expected: RemoteAsrException) {
            assertEquals(RemoteAsrFailure.TIMEOUT, expected.reason)
        }
    }

    @Test
    fun rejectsAudioAboveLimitBeforeSendingRequest() {
        // MAX_AUDIO_BYTES + 1 字节的 WAV 必须在发起请求前被拒绝。
        val oversized = ByteArray(RemoteAsrClient.MAX_AUDIO_BYTES + 1)

        try {
            RemoteAsrClient("http://127.0.0.1:1", "").transcribe(oversized)
            fail("expected RemoteAsrException AUDIO_TOO_LARGE")
        } catch (expected: RemoteAsrException) {
            assertEquals(RemoteAsrFailure.AUDIO_TOO_LARGE, expected.reason)
        }
    }

    @Test
    fun mapsUnreachableHostToNetworkError() {
        // 端口 1 上通常没有服务；连接被拒绝属于 NETWORK_ERROR。
        try {
            RemoteAsrClient("http://127.0.0.1:1", "", timeoutMs = 2_000).transcribe(PcmWav.encodeWav(shortArrayOf(1)))
            fail("expected RemoteAsrException NETWORK_ERROR")
        } catch (expected: RemoteAsrException) {
            assertEquals(RemoteAsrFailure.NETWORK_ERROR, expected.reason)
        }
    }

    // ---------- RemoteAudioBuffer ----------

    @Test
    fun bufferMergesChunksAndClears() {
        val buffer = RemoteAudioBuffer(maxSamples = 10)
        buffer.append(shortArrayOf(1, 2, 3))
        buffer.append(shortArrayOf(4, 5))

        val merged = buffer.takeIfComplete()

        assertEquals(5, merged!!.size)
        assertEquals(1.toShort(), merged[0])
        assertEquals(5.toShort(), merged[4])
        assertEquals(null, buffer.takeIfComplete())
    }

    @Test
    fun bufferMarksOverflowAboveLimit() {
        val limit = RemoteAudioBuffer.maxSamplesForWavLimit(RemoteAsrClient.MAX_AUDIO_BYTES)
        assertEquals((RemoteAsrClient.MAX_AUDIO_BYTES - 44) / 2, limit)

        val buffer = RemoteAudioBuffer(maxSamples = limit)
        buffer.append(ShortArray(limit))
        buffer.append(shortArrayOf(1))
        assertNull(buffer.takeIfComplete())
    }

    // ---------- 辅助 ----------

    private fun baseServerWithStatus(status: Int, payload: String): String =
        startServer { exchange -> respond(exchange, status, payload) }

    private fun transcribeExpectingFailure(base: String): RemoteAsrException =
        try {
            RemoteAsrClient(base, "", timeoutMs = 5_000).transcribe(PcmWav.encodeWav(shortArrayOf(1)))
            fail("expected RemoteAsrException")
            throw IllegalStateException("unreachable")
        } catch (expected: RemoteAsrException) {
            expected
        }

    private fun respond(exchange: HttpExchange, status: Int, payload: String) {
        val bytes = payload.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun <T> assertNotNull(value: T?): T {
        if (value == null) throw AssertionError("unexpected null")
        return value
    }
}
