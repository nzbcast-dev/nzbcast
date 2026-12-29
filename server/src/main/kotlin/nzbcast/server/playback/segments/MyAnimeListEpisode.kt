package nzbcast.server.playback.segments

/** A resolved MyAnimeList entry and 1-based episode number for querying AniSkip. */
internal data class MyAnimeListEpisode(
    val myAnimeListId: Int,
    val episodeNumber: Int,
)
