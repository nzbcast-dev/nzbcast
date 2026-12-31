package nzbcast.api

/** A viewer's remembered subtitle preference for a series, independent of container stream indices. */
sealed interface SubtitleSelection {
    /** Viewer explicitly turned subtitles off. */
    data object Off : SubtitleSelection

    /** Viewer picked a subtitle track of [kind] in [language] (ISO 639-1/639-2 code, or null if untagged). */
    data class Track(
        val language: String?,
        val kind: SubtitleTrackKind,
    ) : SubtitleSelection
}
