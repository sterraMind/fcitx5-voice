package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelMarketCatalogTest {
    @Test
    fun catalogHasUniqueModelsWithValidChecksumsAndSizes() {
        val ids = ModelMarketCatalog.models.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ModelMarketCatalog.models.size >= 5)

        ModelMarketCatalog.models.forEach { model ->
            assertTrue(model.displayName.isNotBlank())
            assertEquals(ModelKind.ASR, model.kind)
            assertTrue(model.family != null)
            assertEquals(model.license.isNotBlank(), true)
            assertTrue(model.sizeBytes > 0L)
            assertEquals("sizeBytes matches sum for ${model.id}", model.sizeBytes, model.files.sumOf { it.sizeBytes })
            val keys = model.files.map { it.key }.toSet()
            assertTrue("model file key for ${model.id}", "model" in keys || "encoder" in keys || "encoderAdaptor" in keys)
            assertTrue("tokens or tokenizer for ${model.id}", "tokens" in keys || "tokenizer" in keys)
            if (model.family == ModelFamily.FUNASR_NANO) {
                val relByKey = model.files.associate { it.key to it.relativePath }
                val tokenizerPath = relByKey.getValue("tokenizer")
                val tokenizerDir = tokenizerPath.substringBeforeLast('/', "")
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

    @Test
    fun bundledEntriesShipInsideTheApkAndNameTheirUpstreamPackage() {
        ModelMarketCatalog.bundled.forEach { model ->
            assertTrue("bundled files carry no download url: ${model.id}", model.files.all { it.urls.isEmpty() })
            assertTrue("upstream package url for ${model.id}", model.downloadUrl.startsWith("https://"))
            assertEquals(model.sizeBytes, model.files.sumOf { it.sizeBytes })
        }
    }
}
