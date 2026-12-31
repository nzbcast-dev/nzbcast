package nzbcast.server.playback

import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import nzbcast.api.TrackChoice
import nzbcast.api.languageCode
import nzbcast.api.trackKind
import nzbcast.server.sources.equivalentTrackCodes

/**
 * The tracks to start [media] on: audio in [rememberedAudioCodes] when present, else [audioCodes] (any, when empty),
 * and subtitles matching [rememberedSubtitle] when present, else full subtitles in [subtitleCodes] when the chosen
 * audio is in another language or [subtitlesAlways]; otherwise forced subtitles (signs), if any. Null when the audio
 * is missing, or full subtitles are needed for another language and missing. Untagged tracks count as a match, so a
 * good release with lazy tags still plays.
 *
 * Remembered choices never cost a release that plays without them: remembered audio that lacks needed subtitles gives
 * way to [audioCodes]. [rememberedSubtitle] counts only with audio in [rememberedSubtitleAudioCodes] (any, when null),
 * since subtitles turned off for a dub are still needed when only the original audio is there.
 */
internal fun chooseTracks(
    media: ProbedMedia,
    audioCodes: List<String>,
    subtitleCodes: List<String>,
    subtitlesAlways: Boolean,
    preferHearingImpaired: Boolean = false,
    rememberedAudioCodes: List<String>? = null,
    rememberedSubtitle: SubtitleSelection? = null,
    rememberedSubtitleAudioCodes: List<String>? = null,
): TrackChoice? {
    val rememberedAudio = rememberedAudioCodes?.let { codes ->
        media.audio.filterNot { it.commentary }.firstInOrderOf(codes)
    }
    val audio = rememberedAudio
        ?: media.audio.firstOrNull { it.isIn(audioCodes) }
        ?: media.audio.firstOrNull { it.isUntagged() || audioCodes.isEmpty() }
        ?: return null

    val effectiveAudioCodes = if (rememberedAudio != null) rememberedAudioCodes else audioCodes
    val usableSubtitle = if (
        audio.fitsRememberedSubtitle(
            rememberedSubtitleAudioCodes = rememberedSubtitleAudioCodes,
            audioCodes = audioCodes,
        )
    ) {
        rememberedSubtitle
    } else {
        null
    }

    if (usableSubtitle == SubtitleSelection.Off) {
        return TrackChoice(
            audioIndex = audio.index,
            subtitleIndex = null,
        )
    }

    if (usableSubtitle is SubtitleSelection.Track) {
        val matched = media.subtitles.matchRememberedSubtitle(
            selection = usableSubtitle,
            preferHearingImpaired = preferHearingImpaired,
        )
        if (matched != null) {
            return TrackChoice(
                audioIndex = audio.index,
                subtitleIndex = matched.index,
            )
        }
    }

    val foreignAudio = effectiveAudioCodes.isNotEmpty() && effectiveAudioCodes.none { it in subtitleCodes }
    val fullSubtitle = media.subtitles.fullSubtitleIn(
        codes = subtitleCodes,
        preferHearingImpaired = preferHearingImpaired,
    )
    if (foreignAudio && fullSubtitle == null) {
        if (rememberedAudio == null) return null

        return chooseTracks(
            media = media,
            audioCodes = audioCodes,
            subtitleCodes = subtitleCodes,
            subtitlesAlways = subtitlesAlways,
            preferHearingImpaired = preferHearingImpaired,
            rememberedSubtitle = rememberedSubtitle,
            rememberedSubtitleAudioCodes = rememberedSubtitleAudioCodes,
        )
    }

    val subtitle = if (foreignAudio || subtitlesAlways) {
        fullSubtitle
    } else {
        media.subtitles.firstOrNull {
            it.forced && !it.commentary && (it.isIn(subtitleCodes) || it.isIn(effectiveAudioCodes))
        }
    }
    return TrackChoice(
        audioIndex = audio.index,
        subtitleIndex = subtitle?.index,
    )
}

private fun List<MediaTrack.Subtitle>.matchRememberedSubtitle(
    selection: SubtitleSelection.Track,
    preferHearingImpaired: Boolean,
): MediaTrack.Subtitle? {
    val matchingKind = filter { it.trackKind() == selection.kind }
    val codes = selection.language?.let(::equivalentTrackCodes).orEmpty()
    val exact = if (codes.isNotEmpty()) {
        matchingKind.firstInOrderOf(codes)
    } else {
        matchingKind.firstOrNull { it.isUntagged() }
    }
    if (exact != null || !selection.kind.isFullSubtitleKind()) return exact

    return fullSubtitleIn(
        codes = codes,
        preferHearingImpaired = preferHearingImpaired,
    )
}

/**
 * Whether this chosen audio track matches [rememberedSubtitleAudioCodes]; untagged audio is treated as matching
 * [audioCodes], so a subtitle choice saved with that language still applies.
 */
private fun MediaTrack.Audio.fitsRememberedSubtitle(
    rememberedSubtitleAudioCodes: List<String>?,
    audioCodes: List<String>,
): Boolean = rememberedSubtitleAudioCodes == null ||
    isIn(rememberedSubtitleAudioCodes) ||
    (isUntagged() && audioCodes.any { it in rememberedSubtitleAudioCodes })

private fun List<MediaTrack.Subtitle>.fullSubtitleIn(
    codes: List<String>,
    preferHearingImpaired: Boolean,
): MediaTrack.Subtitle? {
    val full = filterNot { it.forced || it.commentary }
    return full.filter { it.isIn(codes) }.bestFullSubtitle(preferHearingImpaired)
        ?: full.filter { it.isUntagged() }.bestFullSubtitle(preferHearingImpaired)
}

private fun SubtitleTrackKind.isFullSubtitleKind(): Boolean = when (this) {
    SubtitleTrackKind.DIALOGUE,
    SubtitleTrackKind.HEARING_IMPAIRED,
    SubtitleTrackKind.DUBTITLE -> true
    SubtitleTrackKind.FORCED,
    SubtitleTrackKind.COMMENTARY -> false
}

/** Prefers regular dialogue (or SDH/CC when [preferHearingImpaired]) over dubtitles, keeping container order on ties. */
private fun List<MediaTrack.Subtitle>.bestFullSubtitle(preferHearingImpaired: Boolean): MediaTrack.Subtitle? {
    val order = if (preferHearingImpaired) HEARING_IMPAIRED_SUBTITLE_ORDER else STANDARD_SUBTITLE_ORDER
    return minByOrNull { order.indexOf(it.trackKind()) }
}

private val STANDARD_SUBTITLE_ORDER = listOf(
    SubtitleTrackKind.DIALOGUE,
    SubtitleTrackKind.DUBTITLE,
    SubtitleTrackKind.HEARING_IMPAIRED,
)

private val HEARING_IMPAIRED_SUBTITLE_ORDER = listOf(
    SubtitleTrackKind.HEARING_IMPAIRED,
    SubtitleTrackKind.DIALOGUE,
    SubtitleTrackKind.DUBTITLE,
)

/**
 * The first track in the earliest of [codes] that any track has, so an exact tag beats a merely equivalent one.
 */
private fun <T : MediaTrack> List<T>.firstInOrderOf(codes: List<String>): T? =
    codes.firstNotNullOfOrNull { code -> firstOrNull { it.languageCode() == code } }

private fun MediaTrack.isIn(codes: List<String>) = languageCode() in codes

private fun MediaTrack.isUntagged() = languageCode() == null
