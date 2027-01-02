package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tests for the bundled catalog object and for the repository catalog document
 * (`catalog/models.json`, the remote catalog the app fetches at runtime).
 */
class ModelMarketCatalogTest {
    @Test
    fun catalogObjectCarriesOnlyBundledEntriesAndNoHardcodedDownloadableList() {
        val fieldNames = ModelMarketCatalog::class.java.declaredFields.map { it.name }
        assertTrue("expected a bundled field, got $fieldNames", "bundled" in fieldNames)
        assertTrue("no hardcoded downloadable list may remain: $fieldNames", "models" !in fieldNames)
        assertEquals(2, ModelMarketCatalog.bundled.size)
        assertEquals(
            listOf("sensevoice-zh-en-ja-ko-yue-int8", "punct-ct-transformer-zh-en-int8"),
            ModelMarketCatalog.bundled.map { it.id },
        )
        assertEquals(
            "https://raw.githubusercontent.com/sterraMind/voxstroke/main/catalog/models.json",
            ModelMarketCatalog.DEFAULT_CATALOG_URL,
        )
    }

    @Test
    fun bundledEntriesShipInsideTheApkAndNameTheirUpstreamPackage() {
        ModelMarketCatalog.bundled.forEach { model ->
            assertTrue("bundled files carry no download url: ${model.id}", model.files.all { it.urls.isEmpty() })
            assertTrue("upstream package url for ${model.id}", model.downloadUrl.startsWith("https://"))
            assertEquals(model.sizeBytes, model.files.sumOf { it.sizeBytes })
        }
    }

    @Test
    fun repositoryCatalogDocumentParsesWithAllEntriesIntact() {
        val file = File(File("..", "catalog"), "models.json")
        assertTrue("catalog/models.json must exist next to the app module", file.isFile)
        val result = ModelMarketCatalogParser.parse(file.readText(Charsets.UTF_8))
        assertTrue(result.models.isNotEmpty())
        assertEquals(emptyList<String>(), result.droppedEntryIds)
        assertTrue(result.catalogVersion >= 1L)
        assertTrue(result.updatedAt.isNotBlank())

        val ids = result.models.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        result.models.forEach { model ->
            assertTrue(model.displayName.isNotBlank())
            assertEquals(ModelKind.ASR, model.kind)
            assertTrue(model.family != null)
            assertTrue(model.license.isNotBlank())
            assertTrue(model.sizeBytes > 0L)
            assertEquals("sizeBytes matches sum for ${model.id}", model.sizeBytes, model.files.sumOf { it.sizeBytes })
            val keys = model.files.map { it.key }.toSet()
            assertTrue("model file key for ${model.id}", "model" in keys || "encoder" in keys || "encoderAdaptor" in keys)
            assertTrue("tokens or tokenizer for ${model.id}", "tokens" in keys || "tokenizer" in keys)
            if (model.family == ModelFamily.FUNASR_NANO) {
                val relByKey = model.files.associate { it.key to it.relativePath }
                val tokenizerDir = relByKey.getValue("tokenizer").substringBeforeLast('/', "")
                assertEquals(tokenizerDir, relByKey.getValue("vocab").substringBeforeLast('/', ""))
                assertEquals(tokenizerDir, relByKey.getValue("merges").substringBeforeLast('/', ""))
                assertTrue(tokenizerDir.isNotEmpty())
            }
            model.files.forEach { file ->
                assertTrue(file.sha256.matches(Regex("^[0-9a-f]{64}$")))
                assertTrue(file.sizeBytes > 0L)
                assertTrue(file.urls.isNotEmpty())
                file.urls.forEach { assertTrue(it.startsWith("https://")) }
                assertTrue(!file.relativePath.startsWith("/") && ".." !in file.relativePath.split('/'))
            }
        }
    }
}
