package nzbcast.server.playback

import nzbcast.server.gbToBytes
import nzbcast.server.library.BlockUsageTotals

/** Live cumulative usage for one block account (persisted SQLite totals plus unflushed session deltas). */
data class BlockUsageSnapshot(
    val articles: Long,
    val bytes: Long,
    val quotaGb: Int? = null,
) {
    val quotaBytes: Long?
        get() = quotaGb?.gbToBytes()

    val quotaReached: Boolean
        get() = quotaBytes?.let { bytes >= it } == true
}

internal fun BlockUsageTotals.toSnapshot(): BlockUsageSnapshot = BlockUsageSnapshot(
    articles = articles,
    bytes = bytes,
)
