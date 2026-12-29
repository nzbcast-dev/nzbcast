package nzbcast.server.settings.page

import nzbcast.server.library.SeriesReleaseGroup

/** Current failure counts and release group locks shown in the Maintenance section. */
internal data class MaintenanceState(
    val failedReleaseCount: Long,
    val unavailableTitleCount: Long,
    val hiddenPlayabilityCount: Long,
    val releaseGroups: List<SeriesReleaseGroup>,
    val clampReleaseGroups: Boolean,
    val failureTtlDays: Int,
)
