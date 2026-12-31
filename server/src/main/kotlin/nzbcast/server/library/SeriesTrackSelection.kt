package nzbcast.server.library

import nzbcast.api.SubtitleSelection

/**
 * One TV series with a remembered audio and/or subtitle track preference. [subtitleAudioLanguage] is the audio the
 * [subtitle] choice goes with, or null when that audio was untagged.
 */
data class SeriesTrackSelection(
    val tmdbId: Int,
    val audioLanguage: String?,
    val subtitle: SubtitleSelection?,
    val subtitleAudioLanguage: String?,
    val seriesName: String?,
)
