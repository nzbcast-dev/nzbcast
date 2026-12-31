package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Search cache hit rate and per-indexer query metrics. */
@Serializable
data class SearchStats(
    val totalRequests: Long,
    val cacheHits: Long,
    val indexers: List<IndexerStats>,
)
