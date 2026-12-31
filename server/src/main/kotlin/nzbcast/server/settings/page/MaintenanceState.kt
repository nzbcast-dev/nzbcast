package nzbcast.server.settings.page

import nzbcast.server.library.SeriesReleaseGroup
import nzbcast.server.library.SeriesTrackSelection

/** Current failure counts, per-series locks, and backup availability shown in the Maintenance section. */
internal data class MaintenanceState(
    val failedReleaseCount: Long,
    val unavailableTitleCount: Long,
    val hiddenPlayabilityCount: Long,
    val releaseGroups: List<SeriesReleaseGroup>,
    val clampReleaseGroups: Boolean,
    val trackSelections: List<SeriesTrackSelection> = emptyList(),
    val rememberAudioSelections: Boolean = true,
    val rememberSubtitleSelections: Boolean = true,
    val canDownloadBackup: Boolean,
    val failureTtlDays: Int,
)
