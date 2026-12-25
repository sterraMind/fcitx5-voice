package org.fcitx.fcitx5.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InferenceProviderTest {
    private val existing = mutableSetOf<String>()
    private val fileExists: (String) -> Boolean = { it in existing }

    private fun touch(path: String) {
        existing.add(path)
    }

    @Test
    fun cpuAndNnapiPassThroughWithoutFallback() {
        val cpu = InferenceProvider.resolve("cpu", ModelFamily.SENSE_VOICE, mapOf("model" to "/m/model.onnx"), null, fileExists)
        assertEquals("cpu", cpu.provider)
        assertFalse(cpu.usedFallback)

        val nnapi = InferenceProvider.resolve("nnapi", ModelFamily.SENSE_VOICE, mapOf("model" to "/m/model.onnx"), null, fileExists)
        assertEquals("nnapi", nnapi.provider)
        assertFalse(nnapi.usedFallback)
    }

    @Test
    fun qnnFallsBackToCpuForUnsupportedFamilyOrMissingContextBinary() {
        val nano = InferenceProvider.resolve("qnn", ModelFamily.FUNASR_NANO, mapOf("model" to "/m/llm.onnx"), null, fileExists)
        assertEquals("cpu", nano.provider)
        assertTrue(nano.usedFallback)
        assertNull(nano.qnn)

        val onnxOnly = InferenceProvider.resolve("qnn", ModelFamily.SENSE_VOICE, mapOf("model" to "/m/model.onnx"), null, fileExists)
        assertEquals("cpu", onnxOnly.provider)
        assertTrue(onnxOnly.usedFallback)
        assertNull(onnxOnly.qnn)
    }

    @Test
    fun qnnFallsBackWhenBackendLibraryIsMissing() {
        touch("/qnn/model.bin")
        val result = InferenceProvider.resolve("qnn", ModelFamily.SENSE_VOICE, mapOf("contextBinary" to "/qnn/model.bin"), null, fileExists)
        assertEquals("cpu", result.provider)
        assertTrue(result.usedFallback)
    }

    @Test
    fun qnnActivatesOnlyWithContextBinaryAndBothLibraries() {
        touch("/qnn/model.bin")
        touch("/qnn/libQnnHtp.so")
        touch("/qnn/libQnnSystem.so")
        val files = mapOf(
            "model" to "/m/model.onnx",
            "contextBinary" to "/qnn/model.bin",
            "backendLib" to "/qnn/libQnnHtp.so",
        )
        val decision = InferenceProvider.resolve("qnn", ModelFamily.SENSE_VOICE, files, null, fileExists)
        assertEquals("qnn", decision.provider)
        assertFalse(decision.usedFallback)
        val plan = decision.qnn
        assertNotNull(plan)
        assertEquals("/qnn/model.bin", plan!!.contextBinary)
        assertEquals("/qnn/libQnnHtp.so", plan.backendLib)
        assertEquals("/qnn/libQnnSystem.so", plan.systemLib)
    }

    @Test
    fun bundledQnnLibrariesMustBeRealFiles() {
        val dir = File.createTempFile("qnn-test", "dir")
        dir.delete()
        dir.mkdirs()
        try {
            assertNull(InferenceProvider.findBundledQnnLibraries(dir.absolutePath))
            File(dir, "libQnnHtp.so").writeBytes(byteArrayOf(1, 2, 3))
            assertNull(InferenceProvider.findBundledQnnLibraries(dir.absolutePath))
            File(dir, "libQnnSystem.so").writeBytes(byteArrayOf(4, 5, 6))
            val found = InferenceProvider.findBundledQnnLibraries(dir.absolutePath)
            assertNotNull(found)
            assertTrue(found!!.first.endsWith("libQnnHtp.so"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
