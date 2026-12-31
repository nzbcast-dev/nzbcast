package nzbcast.api

/**
 * The viewer's playback and language preferences, as exchanged between the server and frontends.
 * [audioLanguage] is an ISO 639-2/B code (such as `"eng"`) or null to play each title in its original language.
 * [subtitleLanguage] is an ISO 639-2/B code. When [subtitlesAlways] is false, subtitles show only when the audio is
 * in another language (plus forced subtitles for signs).
 */
data class PlaybackPreferences(
    val audioLanguage: String? = null,
    val subtitleLanguage: String = DEFAULT_SUBTITLE_LANGUAGE,
    val subtitlesAlways: Boolean = false,
    val enableNextEpisodeAutoPlay: Boolean = true,
    val hidePlayedInLatest: Boolean = true,
    val rememberAudioSelections: Boolean = true,
    val rememberSubtitleSelections: Boolean = true,
) {
    companion object {
        const val DEFAULT_SUBTITLE_LANGUAGE = "eng"
    }
}
