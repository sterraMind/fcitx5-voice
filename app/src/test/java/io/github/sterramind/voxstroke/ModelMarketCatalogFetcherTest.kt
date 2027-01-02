package io.github.sterramind.voxstroke

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.sterramind.voxstroke.ModelDownloadManager.HttpException
import io.github.sterramind.voxstroke.ModelDownloadManager.USER_AGENT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress

/**
 * Unit tests for [ModelMarketCatalogFetcher] against a local
 * `com.sun.net.httpserver.HttpServer` (JVM built-in, no new dependencies).
 */
class ModelMarketCatalogFetcherTest {
    private fun startServer(handler: (HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                handler(exchange)
            } catch (_: IOException) {
                // The client may hang up first (oversize test); nothing to do for a local test server.
            }
            exchange.close()
        }
        server.start()
        return server
    }

    private fun HttpServer.catalogUrl(): String = "http://127.0.0.1:${address.port}/catalog/models.json"

    @Test
    fun fetchReturnsBodyOnSuccess() {
        val body = """{"schemaVersion":1,"models":[]}"""
        val server = startServer { exchange ->
            val payload = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        try {
            assertEquals(body, ModelMarketCatalogFetcher().fetch(server.catalogUrl()))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchThrowsHttpExceptionOnNotFound() {
        val server = startServer { exchange ->
            exchange.sendResponseHeaders(404, -1)
        }
        try {
            try {
                ModelMarketCatalogFetcher().fetch(server.catalogUrl())
                org.junit.Assert.fail("expected HttpException")
            } catch (expected: HttpException) {
                assertEquals(404, expected.code)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchThrowsHttpExceptionOnServerError() {
        val server = startServer { exchange ->
            exchange.sendResponseHeaders(500, -1)
        }
        try {
            try {
                ModelMarketCatalogFetcher().fetch(server.catalogUrl())
                org.junit.Assert.fail("expected HttpException")
            } catch (expected: HttpException) {
                assertEquals(500, expected.code)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchRejectsResponseOverFourMiB() {
        val oversized = ByteArray(4 * 1024 * 1024 + 1)
        val server = startServer { exchange ->
            exchange.sendResponseHeaders(200, oversized.size.toLong())
            exchange.responseBody.use { it.write(oversized) }
        }
        try {
            try {
                ModelMarketCatalogFetcher().fetch(server.catalogUrl())
                org.junit.Assert.fail("expected IOException for oversized catalog response")
            } catch (expected: IOException) {
                assertTrue(
                    "unexpected message: ${expected.message}",
                    (expected.message ?: "").contains("exceeds"),
                )
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchSendsCatalogUserAgent() {
        var userAgent: String? = null
        val server = startServer { exchange ->
            userAgent = exchange.requestHeaders.getFirst("User-Agent")
            val payload = "ok".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        try {
            ModelMarketCatalogFetcher().fetch(server.catalogUrl())
            assertEquals(USER_AGENT, userAgent)
        } finally {
            server.stop(0)
        }
    }
}
