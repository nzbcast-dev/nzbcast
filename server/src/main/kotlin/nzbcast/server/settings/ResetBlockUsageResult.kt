package nzbcast.server.settings

import kotlinx.serialization.Serializable

@Serializable
internal data class ResetBlockUsageResult(
    val usageText: String,
    val telemetrySub: String,
    val anyQuotaReached: Boolean,
)
