package nzbcast.server.settings.page

import nzbcast.server.library.SeriesReleaseGroup

/** Current failure counts, release group locks, and backup availability shown in the Maintenance section. */
internal data class MaintenanceState(
    val failedReleaseCount: Long,
    val unavailableTitleCount: Long,
    val hiddenPlayabilityCount: Long,
    val releaseGroups: List<SeriesReleaseGroup>,
    val clampReleaseGroups: Boolean,
    val canDownloadBackup: Boolean,
    val failureTtlDays: Int,
)
