package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Live transfer and metadata summary for one active or recently played stream. */
@Serializable
data class StreamStats(
    val targetLabel: String,
    val releaseName: String,
    val sizeBytes: Long,
    val bytesServed: Long,
    val bytesPerSecond: Long,
    val startedAtEpochMs: Long,
    val lastActivityEpochMs: Long,
    val active: Boolean,
)
