package nzbcast.server.settings.page

/** Current failure counts shown in the Maintenance section. */
internal data class MaintenanceState(
    val failedReleaseCount: Long,
    val unavailableTitleCount: Long,
    val hiddenPlayabilityCount: Long,
    val failureTtlDays: Int,
)
