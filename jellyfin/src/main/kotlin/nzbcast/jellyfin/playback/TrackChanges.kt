package nzbcast.jellyfin.playback

/** Result of comparing a client's reported track indices against its previous baseline. */
internal data class TrackChanges(
    val changed: TrackIndices = TrackIndices(),
    val current: TrackIndices = TrackIndices(),
)
