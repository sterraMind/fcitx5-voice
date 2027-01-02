package io.github.sterramind.voxstroke

import io.github.sterramind.voxstroke.ModelDownloadManager.ID_PATTERN
import io.github.sterramind.voxstroke.ModelDownloadManager.SHA256_PATTERN

/**
 * Strict parser for the remote model-market catalog document (`catalog/models.json`).
 *
 * Whole-document problems (broken JSON, unsupported `schemaVersion`, missing or mistyped
 * top-level fields) reject the entire document via [CatalogRejectException]; problems in a
 * single entry drop only that entry and keep the rest. Unknown top-level and entry fields
 * are ignored so newer catalogs can add fields ahead of an app update.
 *
 * Remote entries must carry at least one HTTPS address per file, so a remote entry can
 * never masquerade as a bundled one (bundled files have no download address by contract).
 *
 * Pure JVM: runs on device and in plain unit tests.
 */
internal object ModelMarketCatalogParser {
    /** schemaVersion values this build understands. */
    private val SUPPORTED_SCHEMA_VERSIONS = setOf(1L)

    /** The document as a whole is unusable (bad JSON, unsupported schema, broken structure). */
    class CatalogRejectException(message: String) : Exception(message)

    data class Result(
        val models: List<MarketModel>,
        val catalogVersion: Long,
        val updatedAt: String,
        /** Ids of entries dropped for being invalid; entries without a valid id are "#<index>". */
        val droppedEntryIds: List<String>,
    )

    fun parse(text: String): Result {
        val root = try {
            Json.parse(text)
        } catch (error: Json.ParseException) {
            throw CatalogRejectException("invalid JSON: ${error.message}")
        }
        if (root !is Map<*, *>) throw CatalogRejectException("top level is not an object")
        val schemaVersion = root.jsonLong("schemaVersion")
            ?: throw CatalogRejectException("schemaVersion is missing or not an integer")
        if (schemaVersion !in SUPPORTED_SCHEMA_VERSIONS) {
            throw CatalogRejectException("unsupported schemaVersion $schemaVersion")
        }
        val catalogVersion = root.jsonLong("catalogVersion")
            ?: throw CatalogRejectException("catalogVersion is missing or not an integer")
        val updatedAt = root.jsonString("updatedAt")?.takeIf { it.isNotEmpty() }
            ?: throw CatalogRejectException("updatedAt is missing or empty")
        val entries = root["models"] as? List<*>
            ?: throw CatalogRejectException("models is missing or not an array")

        val models = mutableListOf<MarketModel>()
        val dropped = mutableListOf<String>()
        val seenIds = mutableSetOf<String>()
        entries.forEachIndexed { index, entry ->
            if (entry !is Map<*, *>) {
                dropped.add("#$index")
                return@forEachIndexed
            }
            val model = runCatching { parseEntry(entry) }.getOrNull()
            when {
                model == null -> {
                    val id = entry.jsonString("id")?.takeIf { Regex(ID_PATTERN).matches(it) } ?: "#$index"
                    dropped.add(id)
                }
                // Duplicate id: keep the first occurrence, drop the later one.
                !seenIds.add(model.id) -> dropped.add(model.id)
                else -> models.add(model)
            }
        }
        return Result(models.toList(), catalogVersion, updatedAt, dropped.toList())
    }

    /** Returns null when the entry is invalid; callers drop it and log its id. */
    private fun parseEntry(entry: Map<*, *>): MarketModel? {
        val id = entry.jsonString("id")?.takeIf { Regex(ID_PATTERN).matches(it) } ?: return null
        val displayName = entry.jsonString("displayName")?.takeIf { it.isNotBlank() } ?: return null
        val kind = entry.jsonString("kind")
            ?.let { code -> ModelKind.entries.firstOrNull { it.name == code } } ?: return null
        val family = entry.jsonString("family")?.takeIf { it.isNotEmpty() }?.let { code ->
            // An unknown family would render an entry that can never be installed; drop it.
            ModelFamily.fromCode(code) ?: return null
        }
        val languages = entry.jsonString("languages")?.takeIf { it.isNotBlank() } ?: return null
        val description = entry.jsonString("description")?.takeIf { it.isNotBlank() } ?: return null
        val descriptionZh = entry.jsonString("descriptionZh")?.takeIf { it.isNotBlank() } ?: return null
        val sizeBytes = entry.jsonLong("sizeBytes")?.takeIf { it > 0L } ?: return null
        val license = entry.jsonString("license")?.takeIf { it.isNotBlank() } ?: return null
        val licenseUrl = entry.jsonString("licenseUrl")?.takeIf { it.isNotBlank() } ?: return null
        val sourceUrl = entry.jsonString("sourceUrl")?.takeIf { it.isNotBlank() } ?: return null
        val downloadUrl = entry.jsonString("downloadUrl")?.takeIf { it.isNotEmpty() }?.let {
            if (it.startsWith("https://")) it else return null
        } ?: ""
        val tags = entry["tags"] as? List<*> ?: return null
        if (tags.any { it !is String }) return null
        val minAppVersionCode = entry.jsonLong("minAppVersionCode")?.takeIf { it >= 0L }?.toInt() ?: 0
        val files = entry["files"] as? List<*> ?: return null
        if (files.isEmpty()) return null
        val marketFiles = files.map { file -> parseFile(file as? Map<*, *> ?: return null) ?: return null }
        if (marketFiles.sumOf { it.sizeBytes } != sizeBytes) return null
        return MarketModel(
            id = id,
            displayName = displayName,
            family = family,
            kind = kind,
            languages = languages,
            description = description,
            descriptionZh = descriptionZh,
            sizeBytes = sizeBytes,
            license = license,
            licenseUrl = licenseUrl,
            sourceUrl = sourceUrl,
            downloadUrl = downloadUrl,
            tags = tags.filterIsInstance<String>(),
            minAppVersionCode = minAppVersionCode,
            files = marketFiles,
        )
    }

    /** Returns null when the file entry is invalid. HTTPS-only urls; remote files are never bundled. */
    private fun parseFile(file: Map<*, *>): MarketFile? {
        val key = file.jsonString("key")?.takeIf { it.isNotBlank() } ?: return null
        val relativePath = file.jsonString("relativePath")?.takeIf { it.isNotBlank() } ?: return null
        if (relativePath.startsWith("/") || relativePath.startsWith("\\")) return null
        if (relativePath.split('/', '\\').any { it == ".." }) return null
        val urls = file["urls"] as? List<*> ?: return null
        if (urls.isEmpty()) return null
        val urlList = urls.map { url -> url as? String ?: return null }
        if (urlList.any { !it.startsWith("https://") }) return null
        val sizeBytes = file.jsonLong("sizeBytes")?.takeIf { it > 0L } ?: return null
        val sha256 = file.jsonString("sha256")?.takeIf { Regex(SHA256_PATTERN).matches(it) } ?: return null
        return MarketFile(key, relativePath, urlList, sizeBytes, sha256)
    }
}

/** Small typed readers over the maps produced by [Json.parse]; they never throw on wrong types. */
internal fun Map<*, *>.jsonString(key: String): String? = this[key] as? String

internal fun Map<*, *>.jsonLong(key: String): Long? = this[key] as? Long
