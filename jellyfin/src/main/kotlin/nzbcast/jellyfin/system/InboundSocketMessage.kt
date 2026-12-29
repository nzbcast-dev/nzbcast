package nzbcast.jellyfin.system

import kotlinx.serialization.Serializable

/** Minimal inbound Jellyfin WebSocket message for dispatching client frames by `MessageType`. */
@Serializable
internal data class InboundSocketMessage(
    val messageType: String? = null,
)
