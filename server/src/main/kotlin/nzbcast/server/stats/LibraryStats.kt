package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Counts of persisted library, watch-state, and maintenance records in SQLite. */
@Serializable
data class LibraryStats(
    val failedReleases: Long,
    val unavailableTitles: Long,
    val hiddenTitles: Long,
    val releaseGroupLocks: Long,
    val trackSelections: Long,
    val myListCount: Long,
    val continueWatchingCount: Long,
)
