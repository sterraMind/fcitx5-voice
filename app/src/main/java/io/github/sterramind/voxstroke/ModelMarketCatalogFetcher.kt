package io.github.sterramind.voxstroke

import io.github.sterramind.voxstroke.ModelDownloadManager.HttpException
import io.github.sterramind.voxstroke.ModelDownloadManager.USER_AGENT
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches the raw catalog document over HTTP(S). Dependency-free and pure JVM so unit
 * tests can point it at a local `com.sun.net.httpserver.HttpServer`.
 */
internal class ModelMarketCatalogFetcher {
    fun fetch(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status !in 200..299) {
                throw HttpException(status, "catalog fetch returned HTTP $status")
            }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val chunk = ByteArray(BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_RESPONSE_BYTES) {
                        throw IOException("catalog response exceeds $MAX_RESPONSE_BYTES bytes")
                    }
                    output.write(chunk, 0, read)
                }
            }
            return output.toByteArray().toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
        const val BUFFER_SIZE = 64 * 1024
    }
}
