package nzbcast.server.playback

import kotlinx.serialization.json.Json
import nzbcast.api.MediaChapter
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.server.playback.FFProbeOutput.CodecType

private val FfprobeJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** Reads `ffprobe -show_format -show_streams -show_chapters -of json` output; null when there is no video to play. */
internal fun parseProbedMedia(
    json: String,
    fallbackSizeBytes: Long? = null,
): ProbedMedia? {
    val output = runCatching { FfprobeJson.decodeFromString<FFProbeOutput>(json) }.getOrNull() ?: return null
    val format = output.format ?: return null
    val container = format.formatName ?: return null
    val video = output.streams.firstOrNull { it.codecType == CodecType.VIDEO && !it.isAttachedPicture() }
        ?: return null
    return ProbedMedia(
        container = container,
        video = video.toVideoTrack(),
        audio = output.streams.filter { it.codecType == CodecType.AUDIO }.map { it.toAudioTrack() },
        durationSeconds = format.duration?.toDoubleOrNull() ?: 0.0,
        subtitles = output.streams.filter { it.codecType == CodecType.SUBTITLE }.map { it.toSubtitleTrack() },
        chapters = output.chapters.mapNotNull { it.toMediaChapter() },
        sizeBytes = format.size?.toLongOrNull() ?: fallbackSizeBytes,
        bitRate = format.bitRate?.toLongOrNull(),
    )
}

/** Cover art in MKV and MP4 shows up as a one-frame video stream. */
private fun FFProbeOutput.Stream.isAttachedPicture(): Boolean = disposition?.attachedPicture == 1

private fun FFProbeOutput.Stream.bitRate(): Long? =
    bitRate?.toLongOrNull() ?: tags?.bitsPerSecond?.toLongOrNull()

private fun FFProbeOutput.Stream.toVideoTrack(): MediaTrack.Video = MediaTrack.Video(
    index = index,
    codec = codecName,
    language = tags?.language,
    title = tags?.title,
    bitRate = bitRate(),
    width = width,
    height = height,
    profile = profile,
    pixelFormat = pixelFormat,
    frameRate = parseFrameRate(averageFrameRate) ?: parseFrameRate(realFrameRate),
)

private fun FFProbeOutput.Stream.toAudioTrack(): MediaTrack.Audio {
    val title = tags?.title
    return MediaTrack.Audio(
        index = index,
        codec = codecName,
        language = tags?.language,
        title = title,
        bitRate = bitRate(),
        channels = channels,
        channelLayout = channelLayout,
        sampleRate = sampleRate?.toIntOrNull(),
        commentary = disposition?.comment == 1 || title.isCommentaryTitle(),
    )
}

private val FULL_SUBTITLE_TITLE = Regex("""(?i)\b(full|dialogue?|main|complete)\b""")
private val FORCED_SUBTITLE_TITLE = Regex(
    """(?i)\b(forced|signs?|songs?|lyrics?|karaoke|typeset(?:ting)?)\b|\bop\s*[/&+-]\s*ed\b""",
)
private val HEARING_IMPAIRED_TITLE = Regex("""(?i)\b(sdh|cc|hoh|closed\s+captions?|hearing\s+impaired)\b""")
private val COMMENTARY_TITLE = Regex("""(?i)\bcommentary\b""")

private fun FFProbeOutput.Stream.toSubtitleTrack(): MediaTrack.Subtitle {
    val title = tags?.title
    return MediaTrack.Subtitle(
        index = index,
        codec = codecName,
        language = tags?.language,
        title = title,
        bitRate = bitRate(),
        forced = disposition?.forced == 1 || title.isForcedSubtitleTitle(),
        hearingImpaired = disposition?.hearingImpaired == 1 || title.isHearingImpairedTitle(),
        commentary = disposition?.comment == 1 || title.isCommentaryTitle(),
    )
}

private fun FFProbeOutput.Chapter.toMediaChapter(): MediaChapter? {
    val start = startTime?.toDoubleOrNull() ?: return null
    val end = endTime?.toDoubleOrNull() ?: return null
    if (start < 0.0 || end <= start) return null

    return MediaChapter(
        title = tags?.title?.trim()?.takeIf { it.isNotEmpty() },
        startSeconds = start,
        endSeconds = end,
    )
}

private fun String?.isForcedSubtitleTitle(): Boolean {
    if (isNullOrBlank()) return false
    if (FULL_SUBTITLE_TITLE.containsMatchIn(this)) return false
    return FORCED_SUBTITLE_TITLE.containsMatchIn(this)
}

private fun String?.isHearingImpairedTitle(): Boolean =
    !isNullOrBlank() && HEARING_IMPAIRED_TITLE.containsMatchIn(this)

private fun String?.isCommentaryTitle(): Boolean =
    !isNullOrBlank() && COMMENTARY_TITLE.containsMatchIn(this)

private fun parseFrameRate(value: String?): Double? {
    if (value.isNullOrBlank()) return null
    if ('/' in value) {
        val parts = value.split('/')
        if (parts.size != 2) return null
        val numerator = parts[0].toLongOrNull() ?: return null
        val denominator = parts[1].toLongOrNull() ?: return null
        if (numerator <= 0L || denominator <= 0L) return null
        return numerator.toDouble() / denominator
    }
    return value.toDoubleOrNull()?.takeIf { it > 0.0 }
}
