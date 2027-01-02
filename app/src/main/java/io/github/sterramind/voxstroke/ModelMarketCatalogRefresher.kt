package io.github.sterramind.voxstroke

/**
 * Orchestrates one catalog refresh: fetch → parse → write the cache. The cache is only
 * written after a document parses cleanly; rejected or failed refreshes leave it
 * untouched so the app keeps showing the last good catalog.
 *
 * Pure JVM: unit tests wire it to a local `com.sun.net.httpserver.HttpServer`.
 */
internal class ModelMarketCatalogRefresher(
    private val fetcher: ModelMarketCatalogFetcher,
    private val store: ModelMarketCatalogStore,
) {
    sealed class Result {
        data class Success(
            val models: List<MarketModel>,
            val catalogVersion: Long,
            val updatedAt: String,
            val fetchedAtEpochMs: Long,
            val droppedEntryIds: List<String>,
        ) : Result()

        /** The document was fetched but rejected by validation; the cache keeps its previous content. */
        data class Rejected(val reason: String) : Result()

        /** The catalog could not be fetched or cached; the cache keeps its previous content. */
        data class Failed(val reason: String) : Result()
    }

    fun refresh(url: String, nowEpochMs: Long): Result {
        val document = try {
            fetcher.fetch(url)
        } catch (error: Exception) {
            return Result.Failed(error.message ?: error.javaClass.simpleName)
        }
        val parsed = try {
            ModelMarketCatalogParser.parse(document)
        } catch (error: Exception) {
            return Result.Rejected(error.message ?: error.javaClass.simpleName)
        }
        try {
            store.save(url, document, parsed.catalogVersion, nowEpochMs)
        } catch (error: Exception) {
            return Result.Failed(error.message ?: error.javaClass.simpleName)
        }
        return Result.Success(
            models = parsed.models,
            catalogVersion = parsed.catalogVersion,
            updatedAt = parsed.updatedAt,
            fetchedAtEpochMs = nowEpochMs,
            droppedEntryIds = parsed.droppedEntryIds,
        )
    }
}
