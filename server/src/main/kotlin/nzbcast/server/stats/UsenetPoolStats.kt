package nzbcast.server.stats

import kotlinx.serialization.Serializable

/**
 * Connections in use and downloads for one Usenet server. [articles] and [bytes] count from the server's start, or for
 * a block account are its saved usage; [bytesSinceStart] and [articlesSinceStart] always count from the start.
 */
@Serializable
data class UsenetPoolStats(
    val label: String,
    val host: String,
    val activeConnections: Int,
    val idleConnections: Int,
    val maxConnections: Int,
    val articles: Long,
    val bytes: Long,
    val articlesSinceStart: Long,
    val bytesSinceStart: Long,
    val bytesPerSecond: Long = 0L,
    val bytesPerSecondHistory: List<Long> = emptyList(),
    val quotaGb: Int? = null,
    val quotaReached: Boolean = false,
)
