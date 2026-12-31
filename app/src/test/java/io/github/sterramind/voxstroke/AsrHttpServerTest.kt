package io.github.sterramind.voxstroke

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AsrHttpServerTest {
    private val token = "test-token"

    private class FakeBackend(
        private val texts: List<String> = listOf("hello", "world"),
        private val segmentSamples: Int = 4,
    ) : AsrServerBackend {
        val transcribed = mutableListOf<ShortArray>()
        var transcribeError: Throwable? = null

        override fun health(): AsrServerHealth = AsrServerHealth("sense-voice", "cpu")

        override fun transcribe(pcm: ShortArray): String {
            transcribed += pcm
            transcribeError?.let { throw it }
            return texts.joinToString(" ")
        }

        override fun openStream(): AsrServerStream = FakeStream()

        override fun closeStream(stream: AsrServerStream) = Unit

        inner class FakeStream : AsrServerStream {
            private var pending = 0
            private var next = 0

            override fun acceptAudio(samples: ShortArray): List<String> {
                pending += samples.size
                val out = mutableListOf<String>()
                while (pending >= segmentSamples && next < texts.size) {
                    pending -= segmentSamples
                    out += texts[next++]
                }
                return out
            }

            override fun finish(): List<String> {
                val out = mutableListOf<String>()
                if (next < texts.size) out += texts[next++]
                return out
            }
        }
    }

    private fun wavBytes(samples: ShortArray, sampleRate: Int = 16_000, channels: Int = 1): ByteArray {
        val dataSize = samples.size * 2
        val out = ByteArrayOutputStream()
        fun le32(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
            out.write((value shr 16) and 0xFF)
            out.write((value shr 24) and 0xFF)
        }

        fun le16(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
        }

        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        le32(36 + dataSize)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        le32(16)
        le16(1)
        le16(channels)
        le32(sampleRate)
        le32(sampleRate * channels * 2)
        le16(channels * 2)
        le16(16)
        out.write("data".toByteArray(Charsets.US_ASCII))
        le32(dataSize)
        for (sample in samples) {
            le16(sample.toInt())
        }
        return out.toByteArray()
    }

    private fun pcmBytes(samples: ShortArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (sample in samples) {
            out.write(sample.toInt() and 0xFF)
            out.write((sample.toInt() shr 8) and 0xFF)
        }
        return out.toByteArray()
    }

    private suspend fun HttpResponse.json(): Map<*, *> = Json.parse(bodyAsText()) as Map<*, *>

    private suspend fun io.ktor.client.HttpClient.postMultipart(
        wav: ByteArray,
        auth: String? = "Bearer $token",
    ): HttpResponse = post("/v1/audio/transcriptions") {
        auth?.let { header(HttpHeaders.Authorization, it) }
        setBody(
            MultiPartFormDataContent(
                formData {
                    append(
                        "file",
                        wav,
                        Headers.build {
                            append(HttpHeaders.ContentType, "audio/wav")
                            append(HttpHeaders.ContentDisposition, "filename=\"sample.wav\"")
                        },
                    )
                },
            ),
        )
    }

    @Test
    fun healthNeedsNoTokenAndReportsModelAndProvider() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token)
        application { with(server) { module() } }
        val response = client.get("/health")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.json()
        assertEquals("ok", body["status"])
        assertEquals("sense-voice", body["model"])
        assertEquals("cpu", body["provider"])
    }

    @Test
    fun transcriptionRejectsMissingOrWrongToken() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token)
        application { with(server) { module() } }
        val wav = wavBytes(ShortArray(16))
        val missing = client.postMultipart(wav, auth = null)
        assertEquals(HttpStatusCode.Unauthorized, missing.status)
        assertEquals("unauthorized", missing.json()["error"])
        val wrong = client.postMultipart(wav, auth = "Bearer nope")
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        assertTrue(wrong.headers[HttpHeaders.WWWAuthenticate]?.contains("Bearer") == true)
    }

    @Test
    fun transcriptionReadsMultipartFileField() = testApplication {
        val backend = FakeBackend()
        val server = AsrHttpServer(backend, token)
        application { with(server) { module() } }
        val wav = wavBytes(shortArrayOf(1, 2, 3, 4))
        val response = client.postMultipart(wav)
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("hello world", response.json()["text"])
        assertEquals(1, backend.transcribed.size)
        assertEquals(listOf<Short>(1, 2, 3, 4), backend.transcribed[0].toList())
    }

    @Test
    fun transcriptionAcceptsRawWavBody() = testApplication {
        val backend = FakeBackend()
        val server = AsrHttpServer(backend, token)
        application { with(server) { module() } }
        val wav = wavBytes(shortArrayOf(5, 6, 7, 8))
        val response = client.post("/v1/audio/transcriptions") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType("audio", "wav"))
            setBody(wav)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("hello world", response.json()["text"])
        assertEquals(listOf<Short>(5, 6, 7, 8), backend.transcribed.single().toList())
    }

    @Test
    fun transcriptionRejectsUnsupportedMediaType() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token)
        application { with(server) { module() } }
        val response = client.post("/v1/audio/transcriptions") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Text.Plain)
            setBody("not audio")
        }
        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
        assertEquals("unsupported_media_type", response.json()["error"])
    }

    @Test
    fun transcriptionRejectsOversizedBodyWith413() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token, maxBodyBytes = 2048)
        application { with(server) { module() } }
        val response = client.postMultipart(wavBytes(ShortArray(4096)))
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertEquals("payload_too_large", response.json()["error"])
    }

    @Test
    fun transcriptionRejectsInvalidWavWith400() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token)
        application { with(server) { module() } }
        val response = client.postMultipart("not a wav".toByteArray())
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("invalid_audio", response.json()["error"])
    }

    @Test
    fun transcriptionRejectsMultipartWithoutFilePartWith400() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token)
        application { with(server) { module() } }
        val response = client.post("/v1/audio/transcriptions") {
            header(HttpHeaders.Authorization, "Bearer $token")
            setBody(MultiPartFormDataContent(formData { append("other", "value") }))
        }
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("missing_file", response.json()["error"])
    }

    @Test
    fun transcriptionMapsEngineUnavailableTo503AndOtherErrorsTo500() = testApplication {
        val backend = FakeBackend()
        val server = AsrHttpServer(backend, token)
        application { with(server) { module() } }
        backend.transcribeError = AsrEngineUnavailableException("model missing")
        val unavailable = client.postMultipart(wavBytes(ShortArray(16)))
        assertEquals(HttpStatusCode.ServiceUnavailable, unavailable.status)
        assertEquals("engine_unavailable", unavailable.json()["error"])
        backend.transcribeError = IllegalStateException("decode failed")
        val failed = client.postMultipart(wavBytes(ShortArray(16)))
        assertEquals(HttpStatusCode.InternalServerError, failed.status)
        assertEquals("transcription_failed", failed.json()["error"])
    }

    @Test
    fun streamPushesPartialThenFinalAndCloses() = testApplication {
        val backend = FakeBackend(texts = listOf("第一段", "第二段"), segmentSamples = 2)
        val server = AsrHttpServer(backend, token)
        application { with(server) { module() } }
        val ws = createClient { install(WebSockets) }
        withTimeout(10_000) {
            val session = ws.webSocketSession("ws://localhost/v1/audio/stream") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            session.send(Frame.Binary(true, pcmBytes(ShortArray(2))))
            val partial = session.incoming.receive() as Frame.Text
            val partialBody = Json.parse(partial.readText()) as Map<*, *>
            assertEquals("partial", partialBody["type"])
            assertEquals("第一段", partialBody["text"])
            session.send(Frame.Text("""{"type":"end"}"""))
            val final = session.incoming.receive() as Frame.Text
            val finalBody = Json.parse(final.readText()) as Map<*, *>
            assertEquals("final", finalBody["type"])
            assertEquals("第一段第二段", finalBody["text"])
            assertTrue(session.incoming.receiveCatching().isClosed)
            assertEquals(1000, session.closeReason.await()?.code?.toInt())
        }
    }

    @Test
    fun streamRejectsHandshakeWithoutToken() = testApplication {
        val server = AsrHttpServer(FakeBackend(), token)
        application { with(server) { module() } }
        val plain = client.get("/v1/audio/stream")
        assertEquals(HttpStatusCode.Unauthorized, plain.status)
        assertEquals("unauthorized", plain.json()["error"])
        val ws = createClient { install(WebSockets) }
        val failed = runCatching {
            withTimeout(10_000) { ws.webSocketSession("ws://localhost/v1/audio/stream") }
        }
        assertTrue(failed.isFailure)
    }

    @Test
    fun streamSecondSessionGetsBusyError() = testApplication {
        val backend = FakeBackend(texts = listOf("one"), segmentSamples = 2)
        val server = AsrHttpServer(backend, token)
        application { with(server) { module() } }
        val ws = createClient { install(WebSockets) }
        withTimeout(10_000) {
            val first = ws.webSocketSession("ws://localhost/v1/audio/stream") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            first.send(Frame.Binary(true, pcmBytes(ShortArray(2))))
            // 第一会话进入流式处理并推出 partial 后再建立第二会话。
            first.incoming.receive()
            val second = ws.webSocketSession("ws://localhost/v1/audio/stream") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            val error = second.incoming.receive() as Frame.Text
            val body = Json.parse(error.readText()) as Map<*, *>
            assertEquals("error", body["type"])
            assertEquals("busy", body["code"])
            assertTrue(second.incoming.receiveCatching().isClosed)
            assertEquals(1013, second.closeReason.await()?.code?.toInt())
            second.close()
            first.send(Frame.Text("""{"type":"end"}"""))
            first.incoming.receive()
            first.close()
        }
    }

    @Test
    fun streamRejectsIncompleteSampleAtEnd() = testApplication {
        val server = AsrHttpServer(FakeBackend(texts = emptyList(), segmentSamples = 1), token)
        application { with(server) { module() } }
        val ws = createClient { install(WebSockets) }
        withTimeout(10_000) {
            val session = ws.webSocketSession("ws://localhost/v1/audio/stream") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            session.send(Frame.Binary(true, byteArrayOf(1, 2, 3)))
            session.send(Frame.Text("""{"type":"end"}"""))
            val error = session.incoming.receive() as Frame.Text
            val body = Json.parse(error.readText()) as Map<*, *>
            assertEquals("error", body["type"])
            assertEquals("invalid_audio", body["code"])
            session.close()
        }
    }

    @Test
    fun streamRejectsUnknownControlFrame() = testApplication {
        val server = AsrHttpServer(FakeBackend(texts = emptyList()), token)
        application { with(server) { module() } }
        val ws = createClient { install(WebSockets) }
        withTimeout(10_000) {
            val session = ws.webSocketSession("ws://localhost/v1/audio/stream") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            session.send(Frame.Text("""{"type":"bogus"}"""))
            val error = session.incoming.receive() as Frame.Text
            val body = Json.parse(error.readText()) as Map<*, *>
            assertEquals("invalid_message", body["code"])
            session.close()
        }
    }

    @Test
    fun streamStopsWhenAudioExceedsDurationLimit() = testApplication {
        val server = AsrHttpServer(FakeBackend(texts = emptyList(), segmentSamples = 4), token, maxStreamSeconds = 1)
        application { with(server) { module() } }
        val ws = createClient { install(WebSockets) }
        withTimeout(10_000) {
            val session = ws.webSocketSession("ws://localhost/v1/audio/stream") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            // 1 秒 16kHz = 16000 采样；多送 100 个采样触发上限。
            session.send(Frame.Binary(true, pcmBytes(ShortArray(16_100))))
            val error = session.incoming.receive() as Frame.Text
            val body = Json.parse(error.readText()) as Map<*, *>
            assertEquals("too_long", body["code"])
            session.close()
        }
    }

    @Test
    fun appendTranscriptJoinsCjkDirectlyAndLatinWithSpace() {
        val cjk = StringBuilder()
        appendTranscript(cjk, "你好")
        appendTranscript(cjk, "世界")
        assertEquals("你好世界", cjk.toString())

        val latin = StringBuilder()
        appendTranscript(latin, "hello")
        appendTranscript(latin, "world")
        assertEquals("hello world", latin.toString())

        val mixed = StringBuilder()
        appendTranscript(mixed, "hello")
        appendTranscript(mixed, "世界")
        assertEquals("hello世界", mixed.toString())
    }
}
