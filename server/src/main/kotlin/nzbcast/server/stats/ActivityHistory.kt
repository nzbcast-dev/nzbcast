package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Rolling network throughput samples at fixed [intervalSeconds] spacing, oldest first. */
@Serializable
data class ActivityHistory(
    val intervalSeconds: Int,
    val usenetBytesPerSecond: List<Long>,
    val streamBytesPerSecond: List<Long>,
)
