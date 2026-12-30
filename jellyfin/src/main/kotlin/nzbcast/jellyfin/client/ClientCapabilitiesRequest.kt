package nzbcast.jellyfin.client

import kotlinx.serialization.Serializable

/** Optional JSON body sent by Jellyfin clients on POST /Sessions/Capabilities and /Sessions/Capabilities/Full. */
@Serializable
internal data class ClientCapabilitiesRequest(
    val deviceProfile: DeviceProfileDto? = null,
)
