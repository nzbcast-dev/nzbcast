package nzbcast.server

/** A (season, episode) coordinate in either TMDB's native numbering or a presented seasonal ordering. */
data class EpisodeNumber(
    val season: Int,
    val episode: Int,
)
