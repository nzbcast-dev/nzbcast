package nzbcast.server

/** Household playback behavior toggles synced between settings and frontends. */
data class PlaybackBehavior(
    val enableNextEpisodeAutoPlay: Boolean = true,
    val hidePlayedInLatest: Boolean = true,
    val rememberAudioSelections: Boolean = true,
    val rememberSubtitleSelections: Boolean = true,
)
