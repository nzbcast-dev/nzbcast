package nzbcast.jellyfin.playback.segments

import nzbcast.api.MediaChapter
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind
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
    fun `omits last 10 percent fallback when fallbackOutroEnabled is false`() {
        val segments = emptyList<MediaChapter>().toMediaSegments(
            itemId = "item-3b",
            durationSeconds = 1000.0,
            isEpisode = true,
            fallbackOutroEnabled = false,
        )

        assertEquals(emptyList(), segments)
    }

    @Test
    fun `keeps named chapters over external timestamps and fills missing types from external`() {
        val chapters = listOf(
            MediaChapter(title = "Intro", startSeconds = 15.0, endSeconds = 105.0),
            MediaChapter(title = "Chapter 2", startSeconds = 105.0, endSeconds = 1440.0),
        )
        val external = listOf(
            MediaSegment(MediaSegmentKind.INTRO, 20.0, 110.0),
            MediaSegment(MediaSegmentKind.OUTRO, 1340.0, 1430.0),
        )

        val segments = chapters.toMediaSegments(
            itemId = "item-5",
            durationSeconds = 1440.0,
            isEpisode = true,
            externalSegments = external,
        )

        assertEquals(listOf(MediaSegmentType.INTRO, MediaSegmentType.OUTRO), segments.map { it.type })
        assertEquals(15L * TICKS_PER_SECOND, segments.first().startTicks)
        assertEquals(1340L * TICKS_PER_SECOND, segments.last().startTicks)
    }

    @Test
    fun `detects unnamed 90-second opening and ending chapters for anime episodes`() {
        val chapters = listOf(
            MediaChapter(title = "Chapter 01", startSeconds = 0.0, endSeconds = 95.0),
            MediaChapter(title = "Chapter 02", startSeconds = 95.0, endSeconds = 185.0),
            MediaChapter(title = "Chapter 03", startSeconds = 185.0, endSeconds = 1315.0),
            MediaChapter(title = "Chapter 04", startSeconds = 1315.0, endSeconds = 1405.0),
            MediaChapter(title = "Chapter 05", startSeconds = 1405.0, endSeconds = 1425.0),
        )

        val segments = chapters.toMediaSegments(
            itemId = "item-6",
            durationSeconds = 1425.0,
            isEpisode = true,
            isAnime = true,
        )

        assertEquals(listOf(MediaSegmentType.INTRO, MediaSegmentType.OUTRO), segments.map { it.type })
        assertEquals(0L, segments.first().startTicks)
        assertEquals(95L * TICKS_PER_SECOND, segments.first().endTicks)
        assertEquals(1315L * TICKS_PER_SECOND, segments.last().startTicks)
        assertEquals(1405L * TICKS_PER_SECOND, segments.last().endTicks)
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
