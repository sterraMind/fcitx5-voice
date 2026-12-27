package org.fcitx.fcitx5.android.voice

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the asset-direct model loading path; no Android types involved. */
class ModelAssetResolutionTest {
    @Test
    fun relativePathJoinsAssetDirWithCatalogRelativePath() {
        assertEquals(
            "models/sensevoice/model.int8.onnx",
            ModelAssetPaths.relativePath("models/sensevoice", "model.int8.onnx"),
        )
        assertEquals(
            "models/punctuation/tokens.txt",
            ModelAssetPaths.relativePath("models/punctuation", "tokens.txt"),
        )
    }

    @Test
    fun relativePathNeverStartsWithSlash() {
        val path = ModelAssetPaths.relativePath("models/sensevoice", "silero_vad.onnx")
        assertFalse(path.startsWith("/"))
        assertTrue(path.startsWith("models/sensevoice/"))
    }

    @Test
    fun relativePathTrimsLeadingSlashesFromBothParts() {
        assertEquals(
            "models/sensevoice/tokens.txt",
            ModelAssetPaths.relativePath("/models/sensevoice/", "/tokens.txt"),
        )
        assertEquals(
            "models/punctuation/model.int8.onnx",
            ModelAssetPaths.relativePath(" models/punctuation ", " model.int8.onnx "),
        )
        assertEquals("models", ModelAssetPaths.relativePath("models", ""))
    }

    @Test
    fun bundledModelFilesResolveInsideTheirAssetDir() {
        listOf(BundledModels.SENSE_VOICE, BundledModels.PUNCTUATION).forEach { definition ->
            val assetDir = requireNotNull(definition.assetDir) { "${definition.id} has no assetDir" }
            assertTrue(definition.isBundled)
            definition.files.forEach { (_, relativePath) ->
                val assetPath = ModelAssetPaths.relativePath(assetDir, relativePath)
                assertTrue("$assetPath must stay under $assetDir", assetPath.startsWith("$assetDir/"))
                assertTrue("$assetPath must be non-empty", assetPath.length > assetDir.length + 1)
            }
        }
    }

    @Test
    fun bundledSenseVoiceMapsCatalogFilesToAssetPaths() {
        val definition = BundledModels.SENSE_VOICE
        val assetDir = requireNotNull(definition.assetDir)
        val mapped = definition.files.mapValues { (_, relativePath) ->
            ModelAssetPaths.relativePath(assetDir, relativePath)
        }
        assertEquals("$assetDir/model.int8.onnx", mapped["model"])
        assertEquals("$assetDir/tokens.txt", mapped["tokens"])
        assertEquals("$assetDir/silero_vad.onnx", mapped["vad"])
    }

    @Test
    fun resolvedModelDefaultsToFilesystemMode() {
        val definition = BundledModels.SENSE_VOICE
        val resolved = ResolvedModel(definition, definition.files.mapValues { (_, path) -> "/data/$path" })
        assertNull(resolved.assetRoot)
        val assetResolved = ResolvedModel(definition, definition.files, assetRoot = "models/sensevoice")
        assertEquals("models/sensevoice", assetResolved.assetRoot)
    }

    @Test
    fun checksumOfKnownStreamMatchesReferenceVector() {
        val digest = ModelChecksum.sha256(ByteArrayInputStream("abc".toByteArray()))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            digest,
        )
    }

    @Test
    fun emptyStreamHasNoChecksum() {
        assertNull(ModelChecksum.sha256(ByteArrayInputStream(ByteArray(0))))
        assertFalse(ModelChecksum.matches(ByteArrayInputStream(ByteArray(0)), null))
    }

    @Test
    fun matchesComparesAgainstExpectedChecksum() {
        val input = ByteArrayInputStream("abc".toByteArray())
        assertTrue(ModelChecksum.matches(input, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))
        assertFalse(ModelChecksum.matches(ByteArrayInputStream("abc".toByteArray()), "0".repeat(64)))
        assertTrue(ModelChecksum.matches(ByteArrayInputStream("abc".toByteArray()), null))
    }
}