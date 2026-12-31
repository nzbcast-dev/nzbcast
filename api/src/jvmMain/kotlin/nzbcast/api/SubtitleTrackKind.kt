package nzbcast.api

private val DUBTITLE_TITLE = Regex("""(?i)\bdubtitles?\b""")

/** Semantic kind of a subtitle track, used to match remembered selections across releases. */
enum class SubtitleTrackKind {
    DIALOGUE,
    FORCED,
    HEARING_IMPAIRED,
    DUBTITLE,
    COMMENTARY,
}

/** Classifies a probed subtitle track by its flags and title. */
fun MediaTrack.Subtitle.trackKind(): SubtitleTrackKind = when {
    commentary -> SubtitleTrackKind.COMMENTARY
    forced -> SubtitleTrackKind.FORCED
    hearingImpaired -> SubtitleTrackKind.HEARING_IMPAIRED
    !title.isNullOrBlank() && DUBTITLE_TITLE.containsMatchIn(title) -> SubtitleTrackKind.DUBTITLE
    else -> SubtitleTrackKind.DIALOGUE
}
