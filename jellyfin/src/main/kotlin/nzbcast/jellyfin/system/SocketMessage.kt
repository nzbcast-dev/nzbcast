package nzbcast.jellyfin.system

import kotlinx.serialization.Serializable
import java.util.UUID

/** Outbound Jellyfin WebSocket envelope, serialized with PascalCase keys via `JellyfinJson`. */
@Serializable
internal data class SocketMessage<T>(
    val messageType: String,
    val data: T? = null,
    val messageId: String = UUID.randomUUID().toString().replace("-", ""),
)
