package nzbcast.server.playback

import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice

private val DUBTITLE_TITLE = Regex("""(?i)\bdubtitles?\b""")

/**
 * The tracks to start [media] on: audio in [audioCodes] (any, when empty), and full subtitles in [subtitleCodes]
 * when the audio is in another language or [subtitlesAlways]; otherwise forced subtitles (signs), if any. Null when
 * the audio is missing, or full subtitles are needed for another language and missing. Untagged tracks count as a
 * match, so a good release with lazy tags still plays.
 */
internal fun chooseTracks(
    media: ProbedMedia,
    audioCodes: List<String>,
    subtitleCodes: List<String>,
    subtitlesAlways: Boolean,
    preferHearingImpaired: Boolean = false,
): TrackChoice? {
    val audio = media.audio.firstOrNull { it.isIn(audioCodes) }
        ?: media.audio.firstOrNull { it.isUntagged() || audioCodes.isEmpty() }
        ?: return null
    val foreignAudio = audioCodes.isNotEmpty() && audioCodes.none { it in subtitleCodes }
    val full = media.subtitles.filterNot { it.forced || it.commentary }
    val fullSubtitle = full.filter { it.isIn(subtitleCodes) }.bestFullSubtitle(preferHearingImpaired)
        ?: full.filter { it.isUntagged() }.bestFullSubtitle(preferHearingImpaired)
    if (foreignAudio && fullSubtitle == null) return null

    val subtitle = if (foreignAudio || subtitlesAlways) {
        fullSubtitle
    } else {
        media.subtitles.firstOrNull {
            it.forced && !it.commentary && (it.isIn(subtitleCodes) || it.isIn(audioCodes))
        }
    }
    return TrackChoice(
        audioIndex = audio.index,
        subtitleIndex = subtitle?.index,
    )
}

/** Prefers regular dialogue (or SDH/CC when [preferHearingImpaired]) over dubtitles, keeping container order on ties. */
private fun List<MediaTrack.Subtitle>.bestFullSubtitle(preferHearingImpaired: Boolean): MediaTrack.Subtitle? {
    val order = if (preferHearingImpaired) HEARING_IMPAIRED_SUBTITLE_ORDER else STANDARD_SUBTITLE_ORDER
    return minByOrNull { order.indexOf(it.fullSubtitleKind()) }
}

private fun MediaTrack.Subtitle.fullSubtitleKind(): FullSubtitleKind = when {
    hearingImpaired -> FullSubtitleKind.HEARING_IMPAIRED
    title.isDubtitleTitle() -> FullSubtitleKind.DUBTITLE
    else -> FullSubtitleKind.DIALOGUE
}

private enum class FullSubtitleKind {
    DIALOGUE,
    DUBTITLE,
    HEARING_IMPAIRED,
}

private val STANDARD_SUBTITLE_ORDER = listOf(
    FullSubtitleKind.DIALOGUE,
    FullSubtitleKind.DUBTITLE,
    FullSubtitleKind.HEARING_IMPAIRED,
)

private val HEARING_IMPAIRED_SUBTITLE_ORDER = listOf(
    FullSubtitleKind.HEARING_IMPAIRED,
    FullSubtitleKind.DIALOGUE,
    FullSubtitleKind.DUBTITLE,
)

private fun String?.isDubtitleTitle(): Boolean =
    !isNullOrBlank() && DUBTITLE_TITLE.containsMatchIn(this)

private fun MediaTrack.isIn(codes: List<String>) = language?.lowercase() in codes

private fun MediaTrack.isUntagged() = language == null || language.equals("und", ignoreCase = true)
