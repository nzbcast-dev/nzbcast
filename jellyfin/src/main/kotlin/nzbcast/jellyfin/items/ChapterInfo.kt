package nzbcast.jellyfin.items

import kotlinx.serialization.Serializable
import nzbcast.api.MediaChapter
import nzbcast.jellyfin.TICKS_PER_SECOND

private const val DEFAULT_CHAPTER_IMAGE_DATE = "0001-01-01T00:00:00.0000000Z"

/** A chapter marker in Jellyfin's `Chapters` list on movie and episode items. */
@Serializable
internal data class ChapterInfo(
    val startPositionTicks: Long,
    val name: String? = null,
    val imageDateModified: String = DEFAULT_CHAPTER_IMAGE_DATE,
)

/** Maps probed [MediaChapter] entries to Jellyfin [ChapterInfo] markers with fallback names. */
internal fun List<MediaChapter>.toChapterInfos(): List<ChapterInfo> = mapIndexed { index, chapter ->
    ChapterInfo(
        startPositionTicks = (chapter.startSeconds * TICKS_PER_SECOND).toLong().coerceAtLeast(0L),
        name = chapter.title ?: "Chapter ${index + 1}",
    )
}
