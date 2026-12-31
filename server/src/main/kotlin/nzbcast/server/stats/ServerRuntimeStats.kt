package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Memory, stream activity, and time since the server started, which saving the settings restarts. */
@Serializable
data class ServerRuntimeStats(
    val uptimeSeconds: Long,
    val heapUsedBytes: Long,
    val heapMaxBytes: Long,
    val activeStreamCount: Int,
    val aggregateBytesPerSecond: Long,
)
