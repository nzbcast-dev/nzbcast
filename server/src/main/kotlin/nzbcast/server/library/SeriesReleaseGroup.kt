package nzbcast.server.library

/** A remembered preferred release group for a single TV series. */
data class SeriesReleaseGroup(
    val tmdbId: Int,
    val releaseGroup: String,
    val seriesName: String? = null,
)
