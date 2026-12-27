package nzbcast.jellyfin.playback.segments

import kotlinx.serialization.Serializable
import nzbcast.api.MediaChapter
import nzbcast.jellyfin.TICKS_PER_SECOND
import java.util.UUID
import kotlin.math.abs

private const val MIN_SHORT_OUTRO_SECONDS = 15.0
private const val MAX_SHORT_OUTRO_SECONDS = 180.0
private const val END_OF_VIDEO_TOLERANCE_SECONDS = 10.0
private const val MIN_FALLBACK_DURATION_SECONDS = 60.0
private const val FALLBACK_OUTRO_START_FRACTION = 0.90

private val INTRO_TITLE = Regex("""(?i)\b(intro|opening|op|title\s+sequence|main\s+titles?)\b""")
private val OUTRO_TITLE = Regex("""(?i)\b(outro|end\s+credits?|credits|ending|ed|closing)\b""")
private val RECAP_TITLE = Regex("""(?i)\b(recap|previously(?:\s+on)?)\b""")
private val PREVIEW_TITLE = Regex("""(?i)\b(preview|next\s+(?:time|episode))\b""")
private val COMMERCIAL_TITLE = Regex("""(?i)\b(commercial|ad\s+break|eyecatch)\b""")

/** One timeline segment returned by Jellyfin's `/MediaSegments/{itemId}` endpoint. */
@Serializable
internal data class MediaSegmentDto(
    val id: String,
    val itemId: String,
    val type: MediaSegmentType,
    val startTicks: Long,
    val endTicks: Long,
)

/**
 * Turns probed chapters into Jellyfin media segments. When no chapter is named as credits/outro, episodes fall back to
 * a short final chapter, and any video with no derived outro falls back to its last 10%.
 */
internal fun List<MediaChapter>.toMediaSegments(
    itemId: String,
    durationSeconds: Double,
    isEpisode: Boolean,
): List<MediaSegmentDto> {
    val named = mapNotNull { chapter ->
        val type = chapter.title.toSegmentType() ?: return@mapNotNull null
        chapter.toSegment(
            itemId = itemId,
            type = type,
        )
    }

    if (named.any { it.type == MediaSegmentType.OUTRO }) return named

    val fallbackOutro = shortFinalChapterOutro(
        itemId = itemId,
        durationSeconds = durationSeconds,
        isEpisode = isEpisode,
    ) ?: tailOutro(
        itemId = itemId,
        durationSeconds = durationSeconds,
    )

    return if (fallbackOutro != null) named + fallbackOutro else named
}

private fun List<MediaChapter>.shortFinalChapterOutro(
    itemId: String,
    durationSeconds: Double,
    isEpisode: Boolean,
): MediaSegmentDto? {
    if (!isEpisode || size < 2) return null

    val last = last()
    if (last.title.toSegmentType() != null) return null

    val length = last.endSeconds - last.startSeconds
    val isCreditsLength = length in MIN_SHORT_OUTRO_SECONDS..MAX_SHORT_OUTRO_SECONDS
    val endsAtVideoEnd = durationSeconds <= 0.0 ||
        abs(durationSeconds - last.endSeconds) <= END_OF_VIDEO_TOLERANCE_SECONDS
    if (!isCreditsLength || !endsAtVideoEnd) return null

    return last.toSegment(
        itemId = itemId,
        type = MediaSegmentType.OUTRO,
    )
}

private fun tailOutro(
    itemId: String,
    durationSeconds: Double,
): MediaSegmentDto? {
    if (durationSeconds < MIN_FALLBACK_DURATION_SECONDS) return null

    return segmentDto(
        itemId = itemId,
        type = MediaSegmentType.OUTRO,
        startSeconds = durationSeconds * FALLBACK_OUTRO_START_FRACTION,
        endSeconds = durationSeconds,
    )
}

private fun MediaChapter.toSegment(
    itemId: String,
    type: MediaSegmentType,
): MediaSegmentDto = segmentDto(
    itemId = itemId,
    type = type,
    startSeconds = startSeconds,
    endSeconds = endSeconds,
)

private fun segmentDto(
    itemId: String,
    type: MediaSegmentType,
    startSeconds: Double,
    endSeconds: Double,
): MediaSegmentDto {
    val startTicks = (startSeconds * TICKS_PER_SECOND).toLong()
    val endTicks = (endSeconds * TICKS_PER_SECOND).toLong()
    val id = UUID.nameUUIDFromBytes("$itemId:${type.name}:$startTicks:$endTicks".toByteArray()).toString()
    return MediaSegmentDto(
        id = id,
        itemId = itemId,
        type = type,
        startTicks = startTicks,
        endTicks = endTicks,
    )
}

private fun String?.toSegmentType(): MediaSegmentType? {
    if (isNullOrBlank()) return null
    return when {
        OUTRO_TITLE.containsMatchIn(this) -> MediaSegmentType.OUTRO
        INTRO_TITLE.containsMatchIn(this) -> MediaSegmentType.INTRO
        RECAP_TITLE.containsMatchIn(this) -> MediaSegmentType.RECAP
        PREVIEW_TITLE.containsMatchIn(this) -> MediaSegmentType.PREVIEW
        COMMERCIAL_TITLE.containsMatchIn(this) -> MediaSegmentType.COMMERCIAL
        else -> null
    }
}
