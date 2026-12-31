package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Queries since the server started, average latency, and health for one indexer. */
@Serializable
data class IndexerStats(
    val slot: Int,
    val name: String,
    val queries: Long,
    val failures: Long,
    val averageLatencyMs: Long,
    val health: IndexerHealth,
    val failureReason: String? = null,
)
