package org.fcitx.fcitx5.android.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads market models with resume support and installs them the same way
 * [ModelManager] expects custom models: files under `models/<id>/` plus a
 * `models/custom-manifests/<id>.json` manifest that [CustomModelManifest.parse] accepts.
 *
 * Progress callbacks are throttled to [PROGRESS_THROTTLE_MS] and posted on the main looper.
 */
internal object ModelDownloadManager {
    private const val TAG = "FCITX5-SENSEVOICE"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val PROGRESS_THROTTLE_MS = 200L
    private const val BUFFER_SIZE = 64 * 1024
    private const val HTTP_PARTIAL_CONTENT = 206
    private const val HTTP_REQUESTED_RANGE_NOT_SATISFIABLE = 416
    private const val USER_AGENT = "Fcitx5SenseVoice-ModelMarket"
    private const val ID_PATTERN = "^[a-z0-9][a-z0-9._-]{0,63}$"
    private const val SHA256_PATTERN = "^[0-9a-fA-F]{64}$"
    private const val STATUS_DOWNLOADING = "downloading"
    private const val STATUS_VERIFYING = "verifying"
    private const val STATUS_COMPLETED = "completed"
    private const val STATUS_FAILED = "failed"

    private class DownloadJob(@Volatile var cancelled: Boolean = false)

    private val jobs = ConcurrentHashMap<String, DownloadJob>()

    fun isDownloading(modelId: String): Boolean = jobs.containsKey(modelId)

    fun cancel(modelId: String) {
        jobs[modelId]?.cancelled = true
    }

    /**
     * Starts the download on a background thread. Throws [IllegalArgumentException] when the
     * catalog entry cannot be installed (wrong kind, missing family, bad id, incomplete files).
     */
    fun download(model: MarketModel, context: Context, onProgress: (ModelDownloadProgress) -> Unit) {
        validate(model)
        val appContext = context.applicationContext
        jobs[model.id]?.cancelled = true
        val job = DownloadJob()
        jobs[model.id] = job
        val totalBytes = model.files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        Thread({ runDownload(appContext, model, job, totalBytes, onProgress) }, "model-download-${model.id}").start()
    }

    /** True when the model directory holds files and its custom manifest exists. */
    fun isInstalled(context: Context, modelId: String): Boolean {
        val modelsRoot = File(context.filesDir, "models")
        val modelDir = File(modelsRoot, modelId)
        if (!modelDir.isDirectory) return false
        if (!modelDir.walkTopDown().any { it.isFile }) return false
        return File(modelsRoot, "custom-manifests/$modelId.json").isFile
    }

    private fun validate(model: MarketModel) {
        require(model.kind == ModelKind.ASR) { "Only ASR models can be installed from the market" }
        val family = requireNotNull(model.family) { "Model ${model.id} has no engine family" }
        require(Regex(ID_PATTERN).matches(model.id)) { "Invalid model id: ${model.id}" }
        require(model.license.isNotBlank()) { "Model license is missing" }
        require(model.sourceUrl.isNotBlank()) { "Model source URL is missing" }
        require(model.files.isNotEmpty()) { "Model ${model.id} has no files" }
        val missing = family.requiredKeys - model.files.map { it.key }.toSet()
        require(missing.isEmpty()) { "Model ${model.id} is missing files: ${missing.joinToString()}" }
        model.files.forEach { file ->
            require(file.urls.isNotEmpty()) { "File ${file.key} has no download URL" }
            require(Regex(SHA256_PATTERN).matches(file.sha256)) { "Invalid SHA-256 for ${file.key}" }
            require(file.relativePath.isNotBlank()) { "File ${file.key} has an empty path" }
            require(!file.relativePath.startsWith("/") && !file.relativePath.startsWith("\\")) {
                "File path must be relative: ${file.relativePath}"
            }
            require(!file.relativePath.split('/', '\\').any { it == ".." }) {
                "File path escapes the model directory: ${file.relativePath}"
            }
        }
    }

    private fun runDownload(
        appContext: Context,
        model: MarketModel,
        job: DownloadJob,
        totalBytes: Long,
        onProgress: (ModelDownloadProgress) -> Unit,
    ) {
        val handler = Handler(Looper.getMainLooper())
        var lastEmitAt = 0L
        fun emit(status: String, downloadedBytes: Long, errorMessage: String? = null) {
            val terminal = status == STATUS_COMPLETED || status == STATUS_FAILED
            val now = SystemClock.uptimeMillis()
            if (!terminal && now - lastEmitAt < PROGRESS_THROTTLE_MS) return
            lastEmitAt = now
            val progress = ModelDownloadProgress(
                modelId = model.id,
                downloadedBytes = downloadedBytes.coerceIn(0L, totalBytes),
                totalBytes = totalBytes,
                status = status,
                errorMessage = errorMessage,
            )
            handler.post {
                // A cancelled or superseded job must not paint over the newer attempt.
                if (!job.cancelled || status == STATUS_COMPLETED) onProgress(progress)
            }
        }
        try {
            emit(STATUS_DOWNLOADING, 0L)
            val modelDir = File(appContext.filesDir, "models/${model.id}")
            modelDir.mkdirs()
            var completedBytes = 0L
            for (file in model.files) {
                if (job.cancelled) throw IOException("Download cancelled")
                val target = File(modelDir, file.relativePath)
                target.parentFile?.mkdirs()
                downloadFile(file, target, job) { written ->
                    emit(STATUS_DOWNLOADING, completedBytes + written)
                }
                completedBytes += file.sizeBytes.coerceAtLeast(0L)
            }
            emit(STATUS_VERIFYING, totalBytes)
            writeManifest(appContext, model)
            // End-to-end check: ModelManager must be able to resolve and verify the model.
            val resolvable = runCatching { ModelManager(appContext).resolve(model.id) }.isSuccess
            if (!resolvable) {
                runCatching { ModelManager(appContext).uninstall(model.id) }
                throw IOException("Installed model failed verification")
            }
            emit(STATUS_COMPLETED, totalBytes)
        } catch (error: Throwable) {
            if (!job.cancelled) {
                Log.w(TAG, "MODEL_DOWNLOAD_FAILED", error)
                emit(STATUS_FAILED, 0L, error.message ?: error.javaClass.simpleName)
            }
        } finally {
            jobs.remove(model.id, job)
        }
    }

    /**
     * Downloads one file, trying every mirror in [MarketFile.urls] until the SHA-256 matches.
     * A `.part` file keeps partial progress; retries resume it with a Range request when the
     * server supports it, and a checksum mismatch deletes it so the next mirror starts fresh.
     */
    private fun downloadFile(
        file: MarketFile,
        target: File,
        job: DownloadJob,
        onBytes: (Long) -> Unit,
    ) {
        val part = File(target.parentFile, "${target.name}.part")
        var lastError: Exception? = null
        for (url in file.urls) {
            if (job.cancelled) return
            try {
                streamToFile(url, part, job, onBytes)
                val expected = file.sha256.lowercase()
                val actual = ModelChecksum.sha256(part)
                if (actual == null || actual != expected) {
                    part.delete()
                    throw IOException("Checksum mismatch for ${file.relativePath}")
                }
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                return
            } catch (error: Exception) {
                if (job.cancelled) return
                lastError = error
            }
        }
        throw lastError ?: IOException("No download URL for ${file.relativePath}")
    }

    private fun streamToFile(url: String, part: File, job: DownloadJob, onBytes: (Long) -> Unit) {
        val existing = if (part.isFile) part.length() else 0L
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val responseCode = connection.responseCode
            val resuming = existing > 0 && (
                responseCode == HTTP_PARTIAL_CONTENT ||
                    responseCode == HTTP_REQUESTED_RANGE_NOT_SATISFIABLE
                )
            if (!resuming && responseCode !in 200..299) {
                throw IOException("HTTP $responseCode for $url")
            }
            if (existing > 0 && !resuming) {
                // The server ignored the Range request; restart this file from scratch.
                part.delete()
            }
            if (resuming && responseCode == HTTP_REQUESTED_RANGE_NOT_SATISFIABLE) {
                // The .part file may already be complete; checksum verification decides.
                return
            }
            val append = resuming && responseCode == HTTP_PARTIAL_CONTENT
            var written = if (append) existing else 0L
            FileOutputStream(part, append).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (job.cancelled) throw IOException("Download cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        onBytes(written)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Writes the flat JSON manifest [CustomModelManifest.parse] expects. Keys stay letter-only
     * (the parser's regex requires it) and values are escaped for its unescape chain.
     */
    private fun writeManifest(appContext: Context, model: MarketModel) {
        val manifestDir = File(appContext.filesDir, "models/custom-manifests")
        manifestDir.mkdirs()
        val filesBlock = model.files.joinToString(", ") { "${jsonString(it.key)}: ${jsonString(it.relativePath)}" }
        val checksumsBlock = model.files.joinToString(", ") { "${jsonString(it.key)}: ${jsonString(it.sha256.lowercase())}" }
        val json = buildString {
            append("{\n")
            append("  \"id\": ${jsonString(model.id)},\n")
            append("  \"displayName\": ${jsonString(model.displayName.ifBlank { model.id })},\n")
            append("  \"family\": ${jsonString(model.family?.name.orEmpty())},\n")
            append("  \"languages\": ${jsonString(model.languages)},\n")
            append("  \"description\": ${jsonString(model.description)},\n")
            append("  \"license\": ${jsonString(model.license)},\n")
            append("  \"sourceUrl\": ${jsonString(model.sourceUrl)},\n")
            append("\"files\": {$filesBlock},\n")
            append("\"checksums\": {$checksumsBlock}\n")
            append("}\n")
        }
        File(manifestDir, "${model.id}.json").writeText(json)
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (character in value) {
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character < ' ') append(' ') else append(character)
            }
        }
        append('"')
    }
}