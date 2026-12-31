package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Playback counters since the server started, and recent streams. */
@Serializable
data class PlaybackStats(
    val openedCount: Long,
    val failedCount: Long,
    val deadReleasesSkipped: Long,
    val averageOpenMs: Long,
    val recentStreams: List<StreamStats>,
)
