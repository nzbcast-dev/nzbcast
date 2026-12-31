package nzbcast.jellyfin.system.user

import kotlinx.serialization.Serializable
import nzbcast.api.PlaybackPreferences

/**
 * The viewer's Jellyfin user configuration. Language, subtitle, auto-play, hide-played-in-latest, and track-memory
 * flags stay in sync with the server's [PlaybackPreferences]; remaining client fields persist in SQLite.
 */
@Serializable
internal data class UserConfiguration(
    val audioLanguagePreference: String? = "",
    val playDefaultAudioTrack: Boolean = true,
    val subtitleLanguagePreference: String? = "",
    val subtitleMode: SubtitlePlaybackMode = SubtitlePlaybackMode.DEFAULT,
    val displayMissingEpisodes: Boolean = false,
    val hidePlayedInLatest: Boolean = true,
    val rememberAudioSelections: Boolean = true,
    val rememberSubtitleSelections: Boolean = true,
    val enableNextEpisodeAutoPlay: Boolean = true,
    val enableLocalPassword: Boolean = false,
    val displayCollectionsView: Boolean = false,
    val castReceiverId: String? = null,
    val groupedFolders: List<String> = emptyList(),
    val orderedViews: List<String> = emptyList(),
    val latestItemsExcludes: List<String> = emptyList(),
    val myMediaExcludes: List<String> = emptyList(),
)

internal fun UserConfiguration.withPlaybackPreferences(preferences: PlaybackPreferences): UserConfiguration = copy(
    audioLanguagePreference = preferences.audioLanguage.orEmpty(),
    playDefaultAudioTrack = preferences.audioLanguage == null,
    subtitleLanguagePreference = preferences.subtitleLanguage,
    subtitleMode = if (preferences.subtitlesAlways) SubtitlePlaybackMode.ALWAYS else SubtitlePlaybackMode.SMART,
    enableNextEpisodeAutoPlay = preferences.enableNextEpisodeAutoPlay,
    hidePlayedInLatest = preferences.hidePlayedInLatest,
    rememberAudioSelections = preferences.rememberAudioSelections,
    rememberSubtitleSelections = preferences.rememberSubtitleSelections,
)

internal fun UserConfiguration.toPlaybackPreferences(): PlaybackPreferences = PlaybackPreferences(
    audioLanguage = if (playDefaultAudioTrack) {
        null
    } else {
        audioLanguagePreference?.trim()?.takeIf { it.isNotEmpty() }
    },
    subtitleLanguage = subtitleLanguagePreference?.trim().orEmpty(),
    subtitlesAlways = subtitleMode == SubtitlePlaybackMode.ALWAYS,
    enableNextEpisodeAutoPlay = enableNextEpisodeAutoPlay,
    hidePlayedInLatest = hidePlayedInLatest,
    rememberAudioSelections = rememberAudioSelections,
    rememberSubtitleSelections = rememberSubtitleSelections,
)
