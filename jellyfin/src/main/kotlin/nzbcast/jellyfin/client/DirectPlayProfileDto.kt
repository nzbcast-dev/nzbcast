package nzbcast.jellyfin.client

import kotlinx.serialization.Serializable

/** One DirectPlayProfile entry inside a Jellyfin DeviceProfile. */
@Serializable
internal data class DirectPlayProfileDto(
    val type: String? = null,
    val videoCodec: String? = null,
)
