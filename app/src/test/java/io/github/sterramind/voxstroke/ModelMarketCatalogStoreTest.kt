package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Unit tests for [ModelMarketCatalogStore]: cache roundtrip, url binding and
 * broken-cache handling. The cache format (`catalog.json` + `catalog.meta.json`)
 * is part of the behavior under test, so the tests reference those file names.
 */
class ModelMarketCatalogStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val url = "https://example.org/catalog/models.json"

    @Test
    fun saveThenLoadReturnsDocumentWithMeta() {
        val store = ModelMarketCatalogStore(temp.newFolder("cache"))
        store.save(url, """{"schemaVersion":1}""", catalogVersion = 7L, fetchedAtEpochMs = 123_456L)
        val cached = store.load(url) ?: error("cache missing after save")
        assertEquals("""{"schemaVersion":1}""", cached.document)
        assertEquals(123_456L, cached.fetchedAtEpochMs)
        assertEquals(7L, cached.catalogVersion)
    }

    @Test
    fun loadReturnsNullBeforeAnySave() {
        val store = ModelMarketCatalogStore(temp.newFolder("empty"))
        assertNull(store.load(url))
    }

    @Test
    fun loadReturnsNullForDifferentUrl() {
        val store = ModelMarketCatalogStore(temp.newFolder("cache"))
        store.save(url, """{"schemaVersion":1}""", catalogVersion = 7L, fetchedAtEpochMs = 1L)
        assertNull(store.load("https://mirror.example.org/catalog/models.json"))
    }

    @Test
    fun loadReturnsNullWhenMetaIsBroken() {
        val dir = temp.newFolder("cache")
        val store = ModelMarketCatalogStore(dir)
        store.save(url, """{"schemaVersion":1}""", catalogVersion = 7L, fetchedAtEpochMs = 1L)
        File(dir, "catalog.meta.json").writeText("{ broken", Charsets.UTF_8)
        assertNull(store.load(url))
    }

    @Test
    fun loadReturnsNullWhenDocumentFileIsMissing() {
        val dir = temp.newFolder("cache")
        val store = ModelMarketCatalogStore(dir)
        store.save(url, """{"schemaVersion":1}""", catalogVersion = 7L, fetchedAtEpochMs = 1L)
        assertTrue(File(dir, "catalog.json").delete())
        assertNull(store.load(url))
    }

    @Test
    fun saveReplacesPreviousDocumentAndMeta() {
        val store = ModelMarketCatalogStore(temp.newFolder("cache"))
        store.save(url, """{"v":1}""", catalogVersion = 1L, fetchedAtEpochMs = 100L)
        store.save(url, """{"v":2}""", catalogVersion = 2L, fetchedAtEpochMs = 200L)
        val cached = store.load(url) ?: error("cache missing after re-save")
        assertEquals("""{"v":2}""", cached.document)
        assertEquals(200L, cached.fetchedAtEpochMs)
        assertEquals(2L, cached.catalogVersion)
    }
}
