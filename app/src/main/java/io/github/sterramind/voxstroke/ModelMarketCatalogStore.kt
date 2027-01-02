package io.github.sterramind.voxstroke

import java.io.File
import java.io.IOException

/**
 * Stores the last successfully fetched catalog document in the app-private
 * `files/model_market/` directory. Two files make up one cache: the raw document
 * (`catalog.json`) and a meta file (`catalog.meta.json`, `{url, fetchedAtEpochMs,
 * catalogVersion}`) written last as the commit marker. [load] only returns a cache whose
 * recorded url matches the requested one, so switching catalog sources invalidates the
 * old cache automatically.
 *
 * Pure JVM: the constructor takes the cache directory, so tests inject a temp folder.
 */
internal class ModelMarketCatalogStore(private val dir: File) {
    data class Cached(
        val document: String,
        val fetchedAtEpochMs: Long,
        val catalogVersion: Long,
    )

    /** Returns the cache bound to [url], or null when absent, bound to another url, or broken. */
    fun load(url: String): Cached? {
        return try {
            val metaFile = File(dir, META_FILE_NAME)
            if (!metaFile.isFile) return null
            val meta = Json.parse(metaFile.readText(Charsets.UTF_8)) as? Map<*, *> ?: return null
            if (meta["url"] != url) return null
            val fetchedAtEpochMs = meta["fetchedAtEpochMs"] as? Long ?: return null
            val catalogVersion = meta["catalogVersion"] as? Long ?: return null
            val documentFile = File(dir, DOCUMENT_FILE_NAME)
            if (!documentFile.isFile) return null
            Cached(documentFile.readText(Charsets.UTF_8), fetchedAtEpochMs, catalogVersion)
        } catch (_: Exception) {
            null
        }
    }

    /** Writes document first, meta last; meta is the commit marker. */
    fun save(url: String, document: String, catalogVersion: Long, fetchedAtEpochMs: Long) {
        dir.mkdirs()
        atomicWrite(File(dir, DOCUMENT_FILE_NAME), document)
        val meta = jsonObject(
            "url" to url,
            "fetchedAtEpochMs" to fetchedAtEpochMs,
            "catalogVersion" to catalogVersion,
        )
        atomicWrite(File(dir, META_FILE_NAME), Json.stringify(meta))
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (target.exists() && !target.delete()) {
            tmp.delete()
            throw IOException("cannot replace ${target.name}")
        }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("rename to ${target.name} failed")
        }
    }

    private companion object {
        const val DOCUMENT_FILE_NAME = "catalog.json"
        const val META_FILE_NAME = "catalog.meta.json"
    }
}
