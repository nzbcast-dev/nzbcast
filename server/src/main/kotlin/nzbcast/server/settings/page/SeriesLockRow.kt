package nzbcast.server.settings.page

/** One series in a Maintenance list, with a [summary] of what is saved for it. */
internal data class SeriesLockRow(
    val tmdbId: Int,
    val seriesName: String?,
    val summary: String,
)
