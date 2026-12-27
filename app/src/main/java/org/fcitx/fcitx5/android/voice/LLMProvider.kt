package org.fcitx.fcitx5.android.voice

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/** Optional post-processing provider that refines a recognized segment before it is committed. */
internal interface LLMProvider {
    fun refine(text: String): String
}

/**
 * Minimal OpenAI-compatible Chat Completions client built on HttpURLConnection.
 * Only used when the user explicitly enables it in settings; failures fall back to the original text.
 */
internal class OpenAiCompatibleLLMProvider(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val systemPrompt: String = LlmSettings.DEFAULT_PROMPT,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) : LLMProvider {
    private val endpoint: String = chatCompletionsEndpoint(baseUrl)

    override fun refine(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || endpoint.isEmpty() || model.isBlank()) return text
        return try {
            requestCompletion(trimmed)?.takeIf { it.isNotBlank() } ?: text
        } catch (error: Throwable) {
            Log.w(TAG, "LLM_REFINE_FAILED", error)
            text
        }
    }

    private fun requestCompletion(text: String): String? {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val body = buildChatRequest(model, systemPrompt, text).toByteArray(StandardCharsets.UTF_8)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.use { stream ->
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            if (code !in 200..299) {
                Log.w(TAG, "LLM_HTTP_ERROR code=$code body=${responseText.take(200)}")
                return null
            }
            return parseChatContent(responseText)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
        const val DEFAULT_TIMEOUT_MS = 15_000
    }
}

internal fun chatCompletionsEndpoint(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
}

internal fun buildChatRequest(model: String, systemPrompt: String, text: String): String =
    Json.stringify(
        jsonObject(
            "model" to model,
            "temperature" to 0,
            "stream" to false,
            "messages" to listOf(
                jsonObject("role" to "system", "content" to systemPrompt),
                jsonObject("role" to "user", "content" to text),
            ),
        )
    )

/** Extracts `choices[0].message.content` from a Chat Completions JSON response. */
internal fun parseChatContent(responseBody: String): String? {
    val root = try {
        Json.parse(responseBody) as? Map<*, *>
    } catch (_: Json.ParseException) {
        null
    } ?: return null
    val choices = root["choices"] as? List<*> ?: return null
    val first = choices.firstOrNull() as? Map<*, *> ?: return null
    val message = first["message"] as? Map<*, *> ?: return null
    return (message["content"] as? String)?.trim()
}
