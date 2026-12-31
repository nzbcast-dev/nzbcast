package nzbcast.server.library

/** SQLite column values representing a persisted [nzbcast.api.SubtitleSelection]. */
internal class SubtitleColumns(
    val mode: String,
    val language: String? = null,
    val kind: String? = null,
)
