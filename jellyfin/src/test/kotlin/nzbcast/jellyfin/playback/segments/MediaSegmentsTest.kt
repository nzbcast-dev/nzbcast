package nzbcast.jellyfin.playback.segments

import nzbcast.api.MediaChapter
import nzbcast.jellyfin.TICKS_PER_SECOND
import kotlin.test.Test
import kotlin.test.assertEquals

class MediaSegmentsTest {
    @Test
    fun `maps named chapters to Jellyfin media segments`() {
        val chapters = listOf(
            MediaChapter(title = "Previously On", startSeconds = 0.0, endSeconds = 30.0),
            MediaChapter(title = "Opening", startSeconds = 30.0, endSeconds = 120.0),
            MediaChapter(title = "Chapter 3", startSeconds = 120.0, endSeconds = 1350.0),
            MediaChapter(title = "End Credits", startSeconds = 1350.0, endSeconds = 1440.0),
        )

        val segments = chapters.toMediaSegments(
            itemId = "item-1",
            durationSeconds = 1440.0,
            isEpisode = true,
        )

        assertEquals(
            expected = listOf(
                MediaSegmentType.RECAP,
                MediaSegmentType.INTRO,
                MediaSegmentType.OUTRO,
            ),
            actual = segments.map { it.type },
        )
        assertEquals(1350L * TICKS_PER_SECOND, segments.last().startTicks)
        assertEquals(1440L * TICKS_PER_SECOND, segments.last().endTicks)
    }

    @Test
    fun `uses short final chapter as outro for episodes without named credits`() {
        val chapters = listOf(
            MediaChapter(title = "Chapter 01", startSeconds = 0.0, endSeconds = 1380.0),
            MediaChapter(title = "Chapter 02", startSeconds = 1380.0, endSeconds = 1440.0),
        )

        val segments = chapters.toMediaSegments(
            itemId = "item-2",
            durationSeconds = 1440.0,
            isEpisode = true,
        )

        assertEquals(1, segments.size)
        assertEquals(MediaSegmentType.OUTRO, segments.single().type)
        assertEquals(1380L * TICKS_PER_SECOND, segments.single().startTicks)
        assertEquals(1440L * TICKS_PER_SECOND, segments.single().endTicks)
    }

    @Test
    fun `falls back to last 10 percent when no chapters can be derived`() {
        val segments = emptyList<MediaChapter>().toMediaSegments(
            itemId = "item-3",
            durationSeconds = 1000.0,
            isEpisode = true,
        )

        assertEquals(1, segments.size)
        assertEquals(MediaSegmentType.OUTRO, segments.single().type)
        assertEquals(900L * TICKS_PER_SECOND, segments.single().startTicks)
        assertEquals(1000L * TICKS_PER_SECOND, segments.single().endTicks)
    }

    @Test
    fun `skips last 10 percent fallback for very short clips`() {
        val segments = emptyList<MediaChapter>().toMediaSegments(
            itemId = "item-4",
            durationSeconds = 30.0,
            isEpisode = false,
        )

        assertEquals(emptyList(), segments)
    }
}
