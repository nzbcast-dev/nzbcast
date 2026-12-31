package nzbcast.api

/**
 * Semantic audio and/or subtitle track choice reported by a frontend during playback. [playingAudioLanguage] is the
 * audio heard when [subtitle] was chosen, since a subtitle choice only makes sense with that audio, and
 * [playingSubtitle] is the subtitle on screen, changed or not.
 */
data class TrackSelection(
    val audioLanguage: String? = null,
    val subtitle: SubtitleSelection? = null,
    val playingAudioLanguage: String? = null,
    val playingSubtitle: SubtitleSelection? = null,
    val seriesName: String? = null,
)
