package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Point-in-time snapshot of live server telemetry returned by GET /settings/stats. */
@Serializable
data class ServerStatsSnapshot(
    val runtime: ServerRuntimeStats,
    val activity: ActivityHistory,
    val playback: PlaybackStats,
    val usenetPools: List<UsenetPoolStats>,
    val search: SearchStats,
    val library: LibraryStats,
)
