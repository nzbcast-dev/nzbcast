package nzbcast.server.library

/** Persisted cumulative usage for one Usenet block account. */
data class BlockUsageTotals(
    val accountKey: String,
    val host: String,
    val articles: Long,
    val bytes: Long,
    val updatedAt: Long,
)
