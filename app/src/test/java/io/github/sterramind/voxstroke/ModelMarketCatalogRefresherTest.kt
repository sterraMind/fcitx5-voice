package io.github.sterramind.voxstroke

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress

/**
 * Unit tests for [ModelMarketCatalogRefresher]: the cache is written only after a
 * document fetches and parses cleanly; rejected or failed refreshes leave the
 * previous cache untouched (cache-first behavior stays intact).
 */
class ModelMarketCatalogRefresherTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)

    private fun validEntry(id: String = "test-model-a"): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "displayName" to "Test Model",
        "kind" to "ASR",
        "family" to "SENSE_VOICE",
        "languages" to "zh,en",
        "description" to "English description",
        "descriptionZh" to "中文描述",
        "sizeBytes" to 300L,
        "license" to "Apache-2.0",
        "licenseUrl" to "https://example.org/license",
        "sourceUrl" to "https://example.org/source",
        "downloadUrl" to "https://example.org/download",
        "tags" to listOf("fast"),
        "files" to listOf(
            linkedMapOf(
                "key" to "model",
                "relativePath" to "test/model.bin",
                "urls" to listOf("https://mirror.example.org/model.bin"),
                "sizeBytes" to 200L,
                "sha256" to shaA,
            ),
            linkedMapOf(
                "key" to "tokens",
                "relativePath" to "test/tokens.txt",
                "urls" to listOf("https://mirror.example.org/tokens.txt"),
                "sizeBytes" to 100L,
                "sha256" to shaB,
            ),
        ),
    )

    private fun validDocument(models: List<Any?>): String = Json.stringify(
        linkedMapOf(
            "schemaVersion" to 1L,
            "catalogVersion" to 7L,
            "updatedAt" to "2026-12-25",
            "models" to models,
        ),
    )

    private fun startServer(handler: (HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                handler(exchange)
            } catch (_: IOException) {
                // Client may hang up early; nothing to do for a local test server.
            }
            exchange.close()
        }
        server.start()
        return server
    }

    private fun HttpServer.catalogUrl(): String = "http://127.0.0.1:${address.port}/catalog/models.json"

    @Test
    fun refreshSuccessWritesCacheAndReturnsModels() {
        val document = validDocument(listOf(validEntry()))
        val server = startServer { exchange ->
            val payload = document.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        val dir = temp.newFolder("cache")
        val store = ModelMarketCatalogStore(dir)
        val refresher = ModelMarketCatalogRefresher(ModelMarketCatalogFetcher(), store)
        try {
            val result = refresher.refresh(server.catalogUrl(), nowEpochMs = 42L)
            assertTrue("expected Success, got $result", result is ModelMarketCatalogRefresher.Result.Success)
            result as ModelMarketCatalogRefresher.Result.Success
            assertEquals(listOf("test-model-a"), result.models.map { it.id })
            assertEquals(7L, result.catalogVersion)
            assertEquals("2026-12-25", result.updatedAt)
            assertEquals(42L, result.fetchedAtEpochMs)
            assertEquals(emptyList<String>(), result.droppedEntryIds)
            val cached = store.load(server.catalogUrl()) ?: error("cache missing after success")
            assertEquals(document, cached.document)
            assertEquals(7L, cached.catalogVersion)
            assertEquals(42L, cached.fetchedAtEpochMs)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rejectedDocumentKeepsPreviousCache() {
        val previous = validDocument(listOf(validEntry()))
        val dir = temp.newFolder("cache")
        val store = ModelMarketCatalogStore(dir)

        val rejectedDocument = Json.stringify(
            linkedMapOf(
                "schemaVersion" to 2L,
                "catalogVersion" to 8L,
                "updatedAt" to "2026-12-26",
                "models" to emptyList<Any?>(),
            ),
        )
        val server = startServer { exchange ->
            val payload = rejectedDocument.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        val refresher = ModelMarketCatalogRefresher(ModelMarketCatalogFetcher(), store)
        try {
            store.save(server.catalogUrl(), previous, catalogVersion = 1L, fetchedAtEpochMs = 100L)
            val result = refresher.refresh(server.catalogUrl(), nowEpochMs = 200L)
            assertTrue("expected Rejected, got $result", result is ModelMarketCatalogRefresher.Result.Rejected)
            val cached = store.load(server.catalogUrl()) ?: error("previous cache must survive a rejected refresh")
            assertEquals(previous, cached.document)
            assertEquals(100L, cached.fetchedAtEpochMs)
            assertEquals(1L, cached.catalogVersion)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFailureKeepsPreviousCache() {
        val previous = validDocument(listOf(validEntry()))
        val dir = temp.newFolder("cache")
        val store = ModelMarketCatalogStore(dir)

        val server = startServer { exchange ->
            exchange.sendResponseHeaders(500, -1)
        }
        val refresher = ModelMarketCatalogRefresher(ModelMarketCatalogFetcher(), store)
        try {
            store.save(server.catalogUrl(), previous, catalogVersion = 1L, fetchedAtEpochMs = 100L)
            val result = refresher.refresh(server.catalogUrl(), nowEpochMs = 200L)
            assertTrue("expected Failed, got $result", result is ModelMarketCatalogRefresher.Result.Failed)
            val cached = store.load(server.catalogUrl()) ?: error("previous cache must survive a failed fetch")
            assertEquals(previous, cached.document)
            assertEquals(100L, cached.fetchedAtEpochMs)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun unresolvableHostFailsWithoutTouchingTheCache() {
        val previous = validDocument(listOf(validEntry()))
        val dir = temp.newFolder("cache")
        val store = ModelMarketCatalogStore(dir)
        val url = "https://example.org/catalog/models.json"
        store.save(url, previous, catalogVersion = 1L, fetchedAtEpochMs = 100L)

        val refresher = ModelMarketCatalogRefresher(ModelMarketCatalogFetcher(), store)
        val result = refresher.refresh("http://127.0.0.1:1/catalog/models.json", nowEpochMs = 200L)
        assertTrue("expected Failed, got $result", result is ModelMarketCatalogRefresher.Result.Failed)
        val cached = store.load(url) ?: error("previous cache must survive a failed fetch")
        assertEquals(previous, cached.document)
    }
}
