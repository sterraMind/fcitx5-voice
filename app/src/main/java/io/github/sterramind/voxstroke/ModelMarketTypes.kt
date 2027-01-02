package io.github.sterramind.voxstroke

/**
 * A downloadable model in the in-app model market.
 * Model files are downloaded individually over HTTPS and verified by SHA-256.
 */
internal data class MarketFile(
    val key: String,
    val relativePath: String,
    val urls: List<String>,
    val sizeBytes: Long,
    val sha256: String,
)

internal data class MarketModel(
    val id: String,
    val displayName: String,
    val family: ModelFamily?,
    val kind: ModelKind,
    val languages: String,
    val description: String,
    val descriptionZh: String,
    val sizeBytes: Long,
    val license: String,
    val licenseUrl: String,
    val sourceUrl: String,
    /** Direct address of the upstream model package for models that ship inside the APK; empty when n/a. */
    val downloadUrl: String = "",
    val tags: List<String> = emptyList(),
    /** Lowest app versionCode that may use this entry; 0 means no restriction. */
    val minAppVersionCode: Int = 0,
    val files: List<MarketFile>,
)

internal data class ModelDownloadProgress(
    val modelId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val status: String,
    val errorMessage: String? = null,
) {
    val progressPercent: Int
        get() = if (totalBytes <= 0L) 0 else ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
}
