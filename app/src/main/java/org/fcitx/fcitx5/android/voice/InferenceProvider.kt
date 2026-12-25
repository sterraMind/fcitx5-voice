package org.fcitx.fcitx5.android.voice

import java.io.File
import java.util.Locale

/**
 * Decides which ONNX Runtime / QNN execution provider is safe to pass to sherpa-onnx.
 *
 * sherpa-onnx's QNN path calls `_Exit(-1)` and dereferences uninitialized graphs when
 * QNN libraries or context binaries are missing or incompatible. We therefore only
 * pass `provider="qnn"` after verifying a real context binary and QNN shared libraries,
 * and otherwise fall back to CPU.
 */
internal object InferenceProvider {
    val SAFE_ORT_PROVIDERS = setOf("cpu", "nnapi", "xnnpack")
    val SUPPORTED_REQUESTS = listOf("cpu", "nnapi", "qnn")

    data class QnnPlan(
        val backendLib: String,
        val contextBinary: String,
        val systemLib: String,
    )

    data class Decision(
        val requestedProvider: String,
        val provider: String,
        val qnn: QnnPlan?,
        val usedFallback: Boolean,
        val reason: String = "",
    )

    fun findBundledQnnLibraries(nativeLibraryDir: String?): Pair<String, String>? {
        if (nativeLibraryDir.isNullOrBlank()) return null
        val dir = File(nativeLibraryDir)
        val backend = File(dir, "libQnnHtp.so")
        val system = File(dir, "libQnnSystem.so")
        return if (backend.isFile && backend.length() > 0L && system.isFile && system.length() > 0L) {
            backend.absolutePath to system.absolutePath
        } else {
            null
        }
    }

    fun resolve(
        requestedProvider: String,
        family: ModelFamily?,
        files: Map<String, String>,
        nativeLibraryDir: String? = null,
        fileExists: (String) -> Boolean = { path -> File(path).isFile },
    ): Decision {
        val normalized = requestedProvider.trim().lowercase(Locale.ROOT).ifEmpty { "cpu" }
        val requested = if (normalized in setOf("npu", "htp")) "qnn" else normalized

        if (requested in SAFE_ORT_PROVIDERS) {
            return Decision(requestedProvider, requested, null, false)
        }
        if (requested != "qnn") {
            return Decision(requestedProvider, "cpu", null, true, "Unsupported provider '$requestedProvider'; using CPU")
        }

        if (family != ModelFamily.SENSE_VOICE && family != ModelFamily.PARAFORMER) {
            return Decision(requestedProvider, "cpu", null, true, "Model family $family does not support QNN; using CPU")
        }

        val modelPath = files["model"].orEmpty()
        val contextBinary = when {
            files["contextBinary"].orEmpty().let { it.isNotEmpty() && fileExists(it) } -> files.getValue("contextBinary")
            (modelPath.endsWith(".bin") || modelPath.endsWith(".so")) && fileExists(modelPath) -> modelPath
            else -> null
        }
        if (contextBinary == null) {
            return Decision(
                requestedProvider,
                "cpu",
                null,
                true,
                "QNN requires a precompiled context binary (.bin/.so); using CPU for standard ONNX models",
            )
        }

        val bundled = findBundledQnnLibraries(nativeLibraryDir)
        val backendLib = listOfNotNull(files["backendLib"], bundled?.first)
            .firstOrNull { fileExists(it) }
        if (backendLib == null) {
            return Decision(
                requestedProvider,
                "cpu",
                null,
                true,
                "QNN backend library libQnnHtp.so is not available to this app; using CPU",
            )
        }
        val systemLib = listOfNotNull(
            files["systemLib"],
            bundled?.second,
            backendLib.substringBeforeLast('/', "").let { dir -> if (dir.isEmpty()) null else "$dir/libQnnSystem.so" },
        ).firstOrNull { fileExists(it) }
        if (systemLib == null) {
            return Decision(
                requestedProvider,
                "cpu",
                null,
                true,
                "QNN system library libQnnSystem.so is not available to this app; using CPU",
            )
        }

        return Decision(
            requestedProvider = requestedProvider,
            provider = "qnn",
            qnn = QnnPlan(backendLib = backendLib, contextBinary = contextBinary, systemLib = systemLib),
            usedFallback = false,
        )
    }
}
