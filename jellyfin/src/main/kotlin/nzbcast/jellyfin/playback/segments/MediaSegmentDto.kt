package nzbcast.jellyfin.playback.segments

import kotlinx.serialization.Serializable
import nzbcast.api.MediaChapter
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind
import nzbcast.jellyfin.TICKS_PER_SECOND
import java.util.UUID
import kotlin.math.abs

private const val MIN_SHORT_OUTRO_SECONDS = 15.0
private const val MAX_SHORT_OUTRO_SECONDS = 180.0
private const val END_OF_VIDEO_TOLERANCE_SECONDS = 10.0
private const val MIN_ANIME_THEME_SECONDS = 80.0
private const val MAX_ANIME_THEME_SECONDS = 100.0
private const val MAX_ANIME_OP_START_SECONDS = 360.0
private const val MAX_ANIME_ED_TAIL_SECONDS = 90.0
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
 * Turns probed chapters and external timestamps into Jellyfin media segments. Named chapters win, external lookups
 * fill any missing segment types, anime episodes check for unnamed ~90s OP/ED chapters, episodes fall back to a short
 * final chapter, and any video still missing an outro falls back to its last 10%.
 */
internal fun List<MediaChapter>.toMediaSegments(
    itemId: String,
    durationSeconds: Double,
    isEpisode: Boolean,
    isAnime: Boolean = false,
    externalSegments: List<MediaSegment> = emptyList(),
): List<MediaSegmentDto> {
    val result = mapNotNull { chapter ->
        val type = chapter.title.toSegmentType() ?: return@mapNotNull null
        chapter.toSegment(
            itemId = itemId,
            type = type,
        )
    }.toMutableList()

    val namedTypes = result.mapTo(mutableSetOf()) { it.type }
    for ((kind, startSeconds, endSeconds) in externalSegments) {
        val type = kind.toSegmentType()
        if (type !in namedTypes) {
            result += segmentDto(
                itemId = itemId,
                type = type,
                startSeconds = startSeconds,
                endSeconds = endSeconds,
            )
        }
    }

    if (isAnime && isEpisode) {
        if (result.none { it.type == MediaSegmentType.INTRO }) {
            animeOpeningChapter(itemId)?.let(result::add)
        }
        if (result.none { it.type == MediaSegmentType.OUTRO }) {
            animeEndingChapter(
                itemId = itemId,
                durationSeconds = durationSeconds,
            )?.let(result::add)
        }
    }

    if (result.none { it.type == MediaSegmentType.OUTRO }) {
        val fallbackOutro = shortFinalChapterOutro(
            itemId = itemId,
            durationSeconds = durationSeconds,
            isEpisode = isEpisode,
        ) ?: tailOutro(
            itemId = itemId,
            durationSeconds = durationSeconds,
        )
        if (fallbackOutro != null) result += fallbackOutro
    }

    return result.sortedBy { it.startTicks }
}

private fun List<MediaChapter>.animeOpeningChapter(itemId: String): MediaSegmentDto? {
    val opening = firstOrNull { chapter ->
        val isUnnamed = chapter.title.toSegmentType() == null
        val isThemeLength = chapter.lengthSeconds() in MIN_ANIME_THEME_SECONDS..MAX_ANIME_THEME_SECONDS
        val startsNearBeginning = chapter.startSeconds <= MAX_ANIME_OP_START_SECONDS
        isUnnamed && isThemeLength && startsNearBeginning
    } ?: return null

    return opening.toSegment(
        itemId = itemId,
        type = MediaSegmentType.INTRO,
    )
}

private fun List<MediaChapter>.animeEndingChapter(
    itemId: String,
    durationSeconds: Double,
): MediaSegmentDto? {
    if (size < 2) return null

    val ending = lastOrNull { chapter ->
        val isUnnamed = chapter.title.toSegmentType() == null
        val isThemeLength = chapter.lengthSeconds() in MIN_ANIME_THEME_SECONDS..MAX_ANIME_THEME_SECONDS
        val endsNearVideoEnd = durationSeconds <= 0.0 ||
            (durationSeconds - chapter.endSeconds) in -END_OF_VIDEO_TOLERANCE_SECONDS..MAX_ANIME_ED_TAIL_SECONDS
        val isAfterBeginning = chapter.startSeconds > MAX_ANIME_OP_START_SECONDS
        isUnnamed && isThemeLength && endsNearVideoEnd && isAfterBeginning
    } ?: return null

    return ending.toSegment(
        itemId = itemId,
        type = MediaSegmentType.OUTRO,
    )
}

private fun MediaChapter.lengthSeconds(): Double = endSeconds - startSeconds

private fun MediaSegmentKind.toSegmentType(): MediaSegmentType = when (this) {
    MediaSegmentKind.INTRO -> MediaSegmentType.INTRO
    MediaSegmentKind.OUTRO -> MediaSegmentType.OUTRO
    MediaSegmentKind.RECAP -> MediaSegmentType.RECAP
    MediaSegmentKind.PREVIEW -> MediaSegmentType.PREVIEW
    MediaSegmentKind.COMMERCIAL -> MediaSegmentType.COMMERCIAL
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
