package nzbcast.jellyfin.playback

import kotlinx.serialization.Serializable

/** Optional JSON body sent by Jellyfin clients on POST /Items/{itemId}/PlaybackInfo. */
@Serializable
internal data class PlaybackInfoRequest(
    val mediaSourceId: String? = null,
)
