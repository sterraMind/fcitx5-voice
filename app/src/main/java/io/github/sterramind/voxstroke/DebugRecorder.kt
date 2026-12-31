package io.github.sterramind.voxstroke

import android.content.Context
import android.os.Environment
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class DebugRecordingSummary(
    val id: String,
    val createdAtMs: Long,
    val durationMs: Long,
    val modelId: String,
    val languageCode: String,
    val provider: String,
    val recognitionText: String,
    val rawText: String,
    val modelSwitchMs: Long? = null,
)

/**
 * Opt-in local diagnostic collection for debugging speech recognition.
 * Stores everything in app-private storage under filesDir/debug_recordings/<sessionId>/.
 * Nothing is uploaded anywhere; users share individual exports explicitly if they want.
 */
internal class DebugRecorder(
    context: Context,
    private val settings: AsrSettings,
) {
    private val appContext = context.applicationContext ?: context
    private val sessionId = "${SESSION_FORMAT.format(Date())}-${(1000..9999).random()}"
    private val audioSamples = ArrayList<ShortArray>()
    private val rawSegments = ArrayList<String>()
    private val finalSegments = ArrayList<String>()
    private var audioCount = 0
    private var finished = false
    private var modelSwitchMs: Long? = null

    private val enabled: Boolean get() = settings.debugModeEnabled

    @Synchronized
    fun appendAudio(samples: ShortArray) {
        if (!enabled || finished || audioCount >= MAX_DEBUG_SAMPLES) return
        val remaining = MAX_DEBUG_SAMPLES - audioCount
        val slice = if (samples.size <= remaining) samples else samples.copyOf(remaining)
        audioSamples.add(slice)
        audioCount += slice.size
    }

    @Synchronized
    fun recordSegment(rawText: String, finalText: String) {
        if (!enabled || finished) return
        if (rawText.isNotBlank()) rawSegments.add(rawText)
        if (finalText.isNotBlank()) finalSegments.add(finalText)
    }

    /** 记录一次缓存命中（模型切换）的实际耗时；未启用或已结束的记录静默忽略。 */
    @Synchronized
    fun recordModelSwitchLatency(switchMs: Long) {
        if (!enabled || finished) return
        modelSwitchMs = switchMs
    }

    @Synchronized
    fun finish(durationMs: Long): File? {
        if (!enabled || finished) return null
        finished = true
        val hasSpeech = audioCount > 0 || rawSegments.isNotEmpty() || finalSegments.isNotEmpty()
        if (!hasSpeech) return null
        return runCatching {
            val dir = File(rootDir(appContext), sessionId).apply { mkdirs() }
            if (settings.debugSaveAudio && audioCount > 0) {
                val wav = File(dir, "audio.wav")
                writeWav(wav, audioSamples, audioCount)
            }
            val rawText = rawSegments.joinToString(" ")
            val finalText = finalSegments.joinToString("")
            val summary = DebugRecordingSummary(
                id = sessionId,
                createdAtMs = sessionStartMillis(sessionId),
                durationMs = durationMs,
                modelId = settings.modelId,
                languageCode = settings.language.code,
                provider = settings.provider,
                recognitionText = finalText,
                rawText = rawText,
                modelSwitchMs = modelSwitchMs,
            )
            val meta = buildMetaJson(summary, SAMPLE_RATE, settings.debugSaveAudio)
            File(dir, "meta.json").writeText(meta, Charsets.UTF_8)
            File(dir, "transcript.txt").writeText(
                "raw: $rawText\nfinal: $finalText\n",
                Charsets.UTF_8,
            )
            Log.i(TAG, "DEBUG_SESSION_SAVED id=$sessionId durationMs=$durationMs chars=${finalText.length}")
            dir
        }.onFailure { Log.w(TAG, "DEBUG_SESSION_SAVE_FAILED", it) }.getOrNull()
    }

    private fun writeWav(file: File, chunks: List<ShortArray>, totalShorts: Int) {
        val byteCount = totalShorts * 2
        val header = ByteArray(44)
        fun writeAscii(offset: Int, value: String) {
            value.toByteArray(Charsets.US_ASCII).forEachIndexed { i, b -> header[offset + i] = b }
        }
        fun writeInt(offset: Int, value: Int) {
            header[offset] = (value and 0xff).toByte()
            header[offset + 1] = ((value ushr 8) and 0xff).toByte()
            header[offset + 2] = ((value ushr 16) and 0xff).toByte()
            header[offset + 3] = ((value ushr 24) and 0xff).toByte()
        }
        fun writeShort(offset: Int, value: Int) {
            header[offset] = (value and 0xff).toByte()
            header[offset + 1] = ((value ushr 8) and 0xff).toByte()
        }
        writeAscii(0, "RIFF")
        writeInt(4, 36 + byteCount)
        writeAscii(8, "WAVE")
        writeAscii(12, "fmt ")
        writeInt(16, 16)
        writeShort(20, 1)
        writeShort(22, 1)
        writeInt(24, SAMPLE_RATE)
        writeInt(28, SAMPLE_RATE * 2)
        writeShort(32, 2)
        writeShort(34, 16)
        writeAscii(36, "data")
        writeInt(40, byteCount)
        FileOutputStream(file).buffered().use { out ->
            out.write(header)
            chunks.forEach { chunk ->
                val bytes = ByteArray(chunk.size * 2)
                chunk.forEachIndexed { index, s ->
                    bytes[index * 2] = (s.toInt() and 0xff).toByte()
                    bytes[index * 2 + 1] = ((s.toInt() ushr 8) and 0xff).toByte()
                }
                out.write(bytes)
            }
        }
    }

    companion object {
        private const val TAG = "Voxstroke"
        private const val SAMPLE_RATE = 16000
        private const val MAX_DEBUG_SAMPLES = 16000 * 120 // 2 minutes cap
        private const val SESSION_FORMAT = "yyyyMMdd-HHmmss"

        private fun rootDir(context: Context): File = File(context.filesDir, "debug_recordings")

        fun isDebugEnabled(context: Context): Boolean = AppSettings(context).load().debugModeEnabled

        private fun sessionStartMillis(id: String): Long = runCatching {
            SimpleDateFormat(SESSION_FORMAT, Locale.US).parse(id.take(15))?.time ?: System.currentTimeMillis()
        }.getOrDefault(System.currentTimeMillis())

        private fun jsonString(value: String): String = buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code >= 32) append(ch) else append("\\u%04x".format(ch.code))
                }
            }
            append('"')
        }

        /** 组装 meta.json 文本；纯函数，单测可用它验证 modelSwitchMs 的写入与回读。 */
        fun buildMetaJson(summary: DebugRecordingSummary, sampleRate: Int, audioSaved: Boolean): String =
            buildString {
                appendLine("{")
                appendLine("  \"id\": \"${summary.id}\",")
                appendLine("  \"createdAtMs\": ${summary.createdAtMs},")
                appendLine("  \"durationMs\": ${summary.durationMs},")
                summary.modelSwitchMs?.let { appendLine("  \"modelSwitchMs\": $it,") }
                appendLine("  \"modelId\": ${jsonString(summary.modelId)},")
                appendLine("  \"languageCode\": ${jsonString(summary.languageCode)},")
                appendLine("  \"provider\": ${jsonString(summary.provider)},")
                appendLine("  \"sampleRate\": $sampleRate,")
                appendLine("  \"audioSaved\": $audioSaved,")
                appendLine("  \"rawText\": ${jsonString(summary.rawText)},")
                appendLine("  \"recognitionText\": ${jsonString(summary.recognitionText)}")
                append("}")
            }

        /** 从 meta.json 文本回读 modelSwitchMs；未记录时返回 null。 */
        fun parseModelSwitchMs(metaText: String): Long? =
            Regex("\"modelSwitchMs\"\\s*:\\s*(\\d+)").find(metaText)?.groupValues?.get(1)?.toLongOrNull()

        fun listSessions(context: Context): List<DebugRecordingSummary> {
            val base = rootDir(context.applicationContext ?: context)
            if (!base.isDirectory) return emptyList()
            val sessions = base.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { dir ->
                val meta = File(dir, "meta.json")
                if (!meta.isFile) return@mapNotNull null
                val text = runCatching { meta.readText(Charsets.UTF_8) }.getOrDefault("")
                fun field(name: String): String? = Regex("\"$name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                    .find(text)?.groupValues?.get(1)?.let { unescape(it) }
                fun num(name: String): Long = Regex("\"$name\"\\s*:\\s*(\\d+)").find(text)
                    ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                DebugRecordingSummary(
                    id = dir.name,
                    createdAtMs = num("createdAtMs").takeIf { it > 0 } ?: dir.lastModified(),
                    durationMs = num("durationMs"),
                    modelId = field("modelId").orEmpty(),
                    languageCode = field("languageCode").orEmpty(),
                    provider = field("provider").orEmpty(),
                    recognitionText = field("recognitionText").orEmpty(),
                    rawText = field("rawText").orEmpty(),
                    modelSwitchMs = parseModelSwitchMs(text),
                )
            }.sortedByDescending { it.createdAtMs }
            return sessions
        }

        private fun unescape(value: String): String = value
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")

        fun readSessionText(context: Context, id: String): String {
            val dir = sessionDir(context, id) ?: return ""
            val transcript = File(dir, "transcript.txt")
            if (transcript.isFile) return transcript.readText(Charsets.UTF_8)
            val meta = File(dir, "meta.json")
            return if (meta.isFile) meta.readText(Charsets.UTF_8) else ""
        }

        fun sessionDir(context: Context, id: String): File? {
            if (!Regex("^[0-9]{8}-[0-9]{6}-[0-9]{4}$").matches(id)) return null
            val dir = File(rootDir(context.applicationContext ?: context), id)
            return if (dir.isDirectory) dir else null
        }

        fun deleteSession(context: Context, id: String): Boolean =
            sessionDir(context, id)?.deleteRecursively() ?: false

        fun clearAll(context: Context): Boolean {
            val base = rootDir(context.applicationContext ?: context)
            return !base.exists() || base.deleteRecursively()
        }

        fun exportSessionZip(context: Context, id: String): File {
            val app = context.applicationContext ?: context
            val dir = sessionDir(app, id) ?: error("Debug session not found: $id")
            val exportDir = File(app.cacheDir, "debug_exports").apply { mkdirs() }
            val zipFile = File(exportDir, "voice-debug-$id.zip")
            ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
                dir.listFiles { f -> f.isFile }.orEmpty().forEach { file ->
                    zip.putNextEntry(ZipEntry("$id/${file.name}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry("README.txt"))
                zip.write(
                    "Voxstroke debug export. Audio stays local until you explicitly share this ZIP.\n".toByteArray(Charsets.UTF_8),
                )
                zip.closeEntry()
            }
            return zipFile
        }
    }
}
