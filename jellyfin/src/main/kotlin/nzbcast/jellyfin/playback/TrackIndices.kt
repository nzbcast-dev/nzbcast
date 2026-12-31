package nzbcast.jellyfin.playback

/** Last-seen audio and subtitle stream indices reported by one client on an active stream. */
internal data class TrackIndices(
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
)
