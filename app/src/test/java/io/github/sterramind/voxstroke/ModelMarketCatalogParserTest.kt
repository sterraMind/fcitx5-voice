package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Unit tests for [ModelMarketCatalogParser]: whole-document rejects vs. per-entry drops.
 * Documents are built with the project's own Json writer so the tests stay dependency-free.
 */
class ModelMarketCatalogParserTest {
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
        "tags" to listOf("fast", "accurate"),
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

    private fun document(models: List<Any?>, schemaVersion: Any? = 1L): String = Json.stringify(
        linkedMapOf(
            "schemaVersion" to schemaVersion,
            "catalogVersion" to 7L,
            "updatedAt" to "2026-12-25",
            "models" to models,
        ),
    )

    private fun expectReject(text: String, messagePart: String? = null) {
        try {
            ModelMarketCatalogParser.parse(text)
            fail("expected CatalogRejectException")
        } catch (expected: ModelMarketCatalogParser.CatalogRejectException) {
            if (messagePart != null) {
                assertTrue(
                    "unexpected message: ${expected.message}",
                    (expected.message ?: "").contains(messagePart),
                )
            }
        }
    }

    @Test
    fun parsesValidDocumentIntoModels() {
        val result = ModelMarketCatalogParser.parse(document(listOf(validEntry())))
        assertEquals(1, result.models.size)
        assertEquals(7L, result.catalogVersion)
        assertEquals("2026-12-25", result.updatedAt)
        assertEquals(emptyList<String>(), result.droppedEntryIds)
        val model = result.models.single()
        assertEquals("test-model-a", model.id)
        assertEquals("Test Model", model.displayName)
        assertEquals(ModelFamily.SENSE_VOICE, model.family)
        assertEquals(ModelKind.ASR, model.kind)
        assertEquals("zh,en", model.languages)
        assertEquals("https://example.org/download", model.downloadUrl)
        assertEquals(0, model.minAppVersionCode)
        assertEquals(listOf("fast", "accurate"), model.tags)
        assertEquals(300L, model.sizeBytes)
        assertEquals(2, model.files.size)
        val modelFile = model.files.first()
        assertEquals("model", modelFile.key)
        assertEquals("test/model.bin", modelFile.relativePath)
        assertEquals(listOf("https://mirror.example.org/model.bin"), modelFile.urls)
        assertEquals(200L, modelFile.sizeBytes)
        assertEquals(shaA, modelFile.sha256)
    }

    @Test
    fun rejectsUnsupportedSchemaVersion() {
        expectReject(document(listOf(validEntry()), schemaVersion = 2L), "unsupported schemaVersion")
    }

    @Test
    fun rejectsNonIntegerSchemaVersion() {
        expectReject(document(listOf(validEntry()), schemaVersion = "1"), "schemaVersion")
    }

    @Test
    fun rejectsMissingTopLevelFields() {
        expectReject(Json.stringify(linkedMapOf<String, Any?>("schemaVersion" to 1L)), "catalogVersion")
        expectReject(
            Json.stringify(
                linkedMapOf<String, Any?>(
                    "schemaVersion" to 1L,
                    "catalogVersion" to 7L,
                    "updatedAt" to "2026-12-25",
                ),
            ),
            "models",
        )
        expectReject(
            Json.stringify(
                linkedMapOf<String, Any?>(
                    "schemaVersion" to 1L,
                    "catalogVersion" to 7L,
                    "models" to listOf(validEntry()),
                ),
            ),
            "updatedAt",
        )
    }

    @Test
    fun rejectsMalformedJsonAndNonObjectTopLevel() {
        expectReject("{ not json", "invalid JSON")
        expectReject("[1, 2]", "not an object")
    }

    @Test
    fun dropsEntryWithInvalidIdButKeepsGoodOne() {
        val broken = validEntry(id = "Bad_Id!")
        val good = validEntry(id = "test-model-b")
        val result = ModelMarketCatalogParser.parse(document(listOf(broken, good)))
        assertEquals(listOf("test-model-b"), result.models.map { it.id })
        // A malformed id cannot be reported, so the drop is recorded by index instead.
        assertEquals(listOf("#0"), result.droppedEntryIds)
    }

    @Test
    fun dropsEntryWithBadChecksumAndKeepsGoodOne() {
        val broken = validEntry(id = "test-model-a").toMutableMap().apply {
            put("files", listOf((validEntry()["files"] as List<*>).first().let { file ->
                (file as Map<*, *>).toMutableMap().apply { put("sha256", "not-a-hash") }
            }, (validEntry()["files"] as List<*>).last()))
        }
        val good = validEntry(id = "test-model-b")
        val result = ModelMarketCatalogParser.parse(document(listOf(broken, good)))
        assertEquals(listOf("test-model-b"), result.models.map { it.id })
        assertEquals(listOf("test-model-a"), result.droppedEntryIds)
    }

    @Test
    fun dropsEntryWithNonHttpsFileUrl() {
        val broken = validEntry(id = "test-model-a").toMutableMap().apply {
            put("files", listOf((validEntry()["files"] as List<*>).first().let { file ->
                (file as Map<*, *>).toMutableMap().apply {
                    put("urls", listOf("http://mirror.example.org/model.bin"))
                }
            }, (validEntry()["files"] as List<*>).last()))
        }
        val result = ModelMarketCatalogParser.parse(document(listOf(broken)))
        assertTrue(result.models.isEmpty())
        assertEquals(listOf("test-model-a"), result.droppedEntryIds)
    }

    @Test
    fun dropsEntryWhenSizeBytesMismatchFileSum() {
        val broken = validEntry(id = "test-model-a").toMutableMap().apply { put("sizeBytes", 999L) }
        val result = ModelMarketCatalogParser.parse(document(listOf(broken)))
        assertTrue(result.models.isEmpty())
        assertEquals(listOf("test-model-a"), result.droppedEntryIds)
    }

    @Test
    fun dropsEntryWithUnknownFamily() {
        val broken = validEntry(id = "test-model-a").toMutableMap().apply { put("family", "NOT_A_FAMILY") }
        val result = ModelMarketCatalogParser.parse(document(listOf(broken)))
        assertTrue(result.models.isEmpty())
        assertEquals(listOf("test-model-a"), result.droppedEntryIds)
    }

    @Test
    fun dropsEntryWithEmptyFiles() {
        val broken = validEntry(id = "test-model-a").toMutableMap().apply { put("files", emptyList<Any?>()) }
        val result = ModelMarketCatalogParser.parse(document(listOf(broken)))
        assertTrue(result.models.isEmpty())
        assertEquals(listOf("test-model-a"), result.droppedEntryIds)
    }

    @Test
    fun dropsEntryWithEscapingOrAbsoluteFilePath() {
        val escaping = validEntry(id = "test-model-a").toMutableMap().apply {
            put("files", listOf((validEntry()["files"] as List<*>).first().let { file ->
                (file as Map<*, *>).toMutableMap().apply { put("relativePath", "../evil.bin") }
            }, (validEntry()["files"] as List<*>).last()))
        }
        val absolute = validEntry(id = "test-model-b").toMutableMap().apply {
            put("files", listOf((validEntry()["files"] as List<*>).first().let { file ->
                (file as Map<*, *>).toMutableMap().apply { put("relativePath", "/abs/model.bin") }
            }, (validEntry()["files"] as List<*>).last()))
        }
        val result = ModelMarketCatalogParser.parse(document(listOf(escaping, absolute)))
        assertTrue(result.models.isEmpty())
        assertEquals(listOf("test-model-a", "test-model-b"), result.droppedEntryIds)
    }

    @Test
    fun dropsLaterDuplicateId() {
        val first = validEntry(id = "test-model-a")
        val second = validEntry(id = "test-model-a").toMutableMap().apply {
            put("displayName", "Second Copy")
        }
        val result = ModelMarketCatalogParser.parse(document(listOf(first, second)))
        assertEquals(listOf("test-model-a"), result.models.map { it.id })
        assertEquals("First copy wins", "Test Model", result.models.single().displayName)
        assertEquals(listOf("test-model-a"), result.droppedEntryIds)
    }

    @Test
    fun toleratesUnknownFieldsAtBothLevels() {
        val entry = validEntry(id = "test-model-a").toMutableMap().apply { put("futureEntryField", "x") }
        val text = Json.stringify(
            linkedMapOf(
                "schemaVersion" to 1L,
                "catalogVersion" to 7L,
                "updatedAt" to "2026-12-25",
                "futureTopLevelField" to listOf("anything"),
                "models" to listOf(entry),
            ),
        )
        val result = ModelMarketCatalogParser.parse(text)
        assertEquals(1, result.models.size)
        assertEquals(emptyList<String>(), result.droppedEntryIds)
    }

    @Test
    fun parsesOptionalFields() {
        val entry = validEntry(id = "test-model-a").toMutableMap().apply {
            put("minAppVersionCode", 15L)
            remove("family")
            remove("downloadUrl")
        }
        val result = ModelMarketCatalogParser.parse(document(listOf(entry)))
        val model = result.models.single()
        assertEquals(15, model.minAppVersionCode)
        assertEquals(null, model.family)
        assertEquals("", model.downloadUrl)
        assertEquals(emptyList<String>(), result.droppedEntryIds)
    }
}
