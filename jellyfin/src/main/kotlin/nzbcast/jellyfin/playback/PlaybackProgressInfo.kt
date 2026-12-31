package nzbcast.jellyfin.playback

import kotlinx.serialization.Serializable

/** What a client reports as it starts, plays and stops an item. */
@Serializable
internal data class PlaybackProgressInfo(
    val itemId: String,
    val mediaSourceId: String? = null,
    val positionTicks: Long? = null,
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
)
