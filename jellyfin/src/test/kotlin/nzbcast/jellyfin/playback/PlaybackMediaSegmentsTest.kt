package nzbcast.jellyfin.playback

import kotlinx.coroutines.test.runTest
import nzbcast.api.FrontendSettings
import nzbcast.api.MediaChapter
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.toChapterInfos
import nzbcast.jellyfin.playback.segments.MediaSegmentPage
import nzbcast.jellyfin.playback.segments.MediaSegmentType
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackMediaSegmentsTest {
    private val core = FakeCore()
    private val sessions = PlaybackSessions(core)
    private val coordinator = PlaybackCoordinator(
        core = core,
        sessions = sessions,
    )
    private val episodeRef = ItemRef.Episode(
        tmdbId = 42,
        season = 1,
        episode = 3,
    )
    private val episodeTarget = PlayTarget.Episode(
        tmdbId = 42,
        season = 1,
        episode = 3,
    )

    private val movieRef = ItemRef.Movie(tmdbId = 99)
    private val movieTarget = PlayTarget.Movie(tmdbId = 99)

    @Test
    fun `returns empty without starting a release when nothing is held`() = runTest {
        val page = coordinator.mediaSegments(episodeRef.id())

        assertEquals(MediaSegmentPage.EMPTY, page)
        assertEquals(0, core.plays.size)
    }

    @Test
    fun `returns segments for a held release and filters by includeTypes`() = runTest {
        val streamId = coordinator.ensureStream(episodeTarget)!!.streamId
        core.probes[streamId] = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "h264",
            ),
            audio = emptyList(),
            durationSeconds = 1440.0,
            chapters = listOf(
                MediaChapter(title = "Intro", startSeconds = 0.0, endSeconds = 80.0),
                MediaChapter(title = "Main", startSeconds = 80.0, endSeconds = 1350.0),
                MediaChapter(title = "Credits", startSeconds = 1350.0, endSeconds = 1440.0),
            ),
        )

        val all = coordinator.mediaSegments(episodeRef.id())
        val outroOnly = coordinator.mediaSegments(
            itemId = episodeRef.id(),
            includeTypes = setOf(MediaSegmentType.OUTRO),
        )

        assertEquals(listOf(MediaSegmentType.INTRO, MediaSegmentType.OUTRO), all.items.map { it.type })
        assertEquals(listOf(MediaSegmentType.OUTRO), outroOnly.items.map { it.type })
        assertEquals(1, outroOnly.totalRecordCount)
    }

    @Test
    fun `serializes MediaSegmentPage with PascalCase Jellyfin fields`() = runTest {
        val streamId = coordinator.ensureStream(episodeTarget)!!.streamId
        core.probes[streamId] = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "h264",
            ),
            audio = emptyList(),
            durationSeconds = 1000.0,
        )

        val json = JellyfinJson.encodeToString(coordinator.mediaSegments(episodeRef.id()))

        assertTrue(""""Type":"Outro"""" in json, json)
        assertTrue(""""StartTicks":9000000000""" in json, json)
        assertTrue(""""EndTicks":10000000000""" in json, json)
        assertTrue(""""TotalRecordCount":1""" in json, json)
    }

    @Test
    fun `uses external segments from core when chapters are unmarked`() = runTest {
        val streamId = coordinator.ensureStream(episodeTarget)!!.streamId
        core.probes[streamId] = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "h264",
            ),
            audio = emptyList(),
            durationSeconds = 1420.0,
        )
        core.segmentsByEpisode[episodeTarget] = listOf(
            MediaSegment(MediaSegmentKind.INTRO, 45.0, 135.0),
            MediaSegment(MediaSegmentKind.OUTRO, 1330.0, 1420.0),
        )

        val page = coordinator.mediaSegments(episodeRef.id())

        assertEquals(listOf(MediaSegmentType.INTRO, MediaSegmentType.OUTRO), page.items.map { it.type })
        assertEquals(450_000_000L, page.items.first().startTicks)
        assertEquals(13_300_000_000L, page.items.last().startTicks)
    }

    @Test
    fun `playbackInfo caches probed chapters until stopped and serializes Jellyfin ChapterInfo`() = runTest {
        givenPlayableMedia(
            durationSeconds = 1440.0,
            chapters = listOf(
                MediaChapter(title = "Intro", startSeconds = 0.0, endSeconds = 85.0),
                MediaChapter(title = null, startSeconds = 85.0, endSeconds = 1440.0),
            ),
        )

        assertEquals(emptyList(), coordinator.probedChapters(episodeTarget))

        coordinator.playbackInfo(
            itemId = episodeRef.id(),
            target = episodeTarget,
        )!!
        val chapters = coordinator.probedChapters(episodeTarget).toChapterInfos()
        assertEquals(2, chapters.size)
        assertEquals(0L, chapters[0].startPositionTicks)
        assertEquals("Intro", chapters[0].name)
        assertEquals(850_000_000L, chapters[1].startPositionTicks)
        assertEquals("Chapter 2", chapters[1].name)

        val chapterJson = JellyfinJson.encodeToString(chapters.first())
        assertTrue(""""StartPositionTicks":0""" in chapterJson, chapterJson)
        assertTrue(""""Name":"Intro"""" in chapterJson, chapterJson)
        assertTrue(""""ImageDateModified":"0001-01-01T00:00:00.0000000Z"""" in chapterJson, chapterJson)

        coordinator.stop(
            PlaybackProgressInfo(
                itemId = episodeRef.id(),
                positionTicks = 0L,
            ),
        )
        assertEquals(emptyList(), coordinator.probedChapters(episodeTarget))
    }

    @Test
    fun `playbackInfo sets hasSegments true when external segments are enabled`() = runTest {
        core.frontendSettings = FrontendSettings(
            externalSegmentsEnabled = true,
            fallbackOutroEnabled = false,
        )
        givenPlayableMedia(durationSeconds = 1440.0)

        val info = coordinator.playbackInfo(
            itemId = episodeRef.id(),
            target = episodeTarget,
        )!!
        assertTrue(info.mediaSources.first().hasSegments)
    }

    @Test
    fun `playbackInfo leaves hasSegments false when nothing can supply segments`() = runTest {
        core.frontendSettings = FrontendSettings(
            externalSegmentsEnabled = false,
            fallbackOutroEnabled = false,
        )
        givenPlayableMedia(durationSeconds = 1440.0)

        val info = coordinator.playbackInfo(
            itemId = episodeRef.id(),
            target = episodeTarget,
        )!!
        assertFalse(info.mediaSources.first().hasSegments)
    }

    @Test
    fun `movies never expose skip segments or set hasSegments`() = runTest {
        core.frontendSettings = FrontendSettings(
            externalSegmentsEnabled = true,
            fallbackOutroEnabled = true,
        )
        core.sourcesByTarget[movieTarget] = listOf(
            source(
                id = "src-1",
                releaseName = "Sample.Movie.2024.1080p.WEB-DL-GroupA",
                resolution = 1080,
            ),
            source(
                id = "src-2",
                releaseName = "Sample.Movie.2024.2160p.WEB-DL-GroupB",
                resolution = 2160,
            ),
        )
        givenPlayableMedia(
            durationSeconds = 7200.0,
            chapters = listOf(
                MediaChapter(
                    title = "Intro",
                    startSeconds = 0.0,
                    endSeconds = 90.0,
                ),
                MediaChapter(
                    title = "Main",
                    startSeconds = 90.0,
                    endSeconds = 6900.0,
                ),
                MediaChapter(
                    title = "End Credits",
                    startSeconds = 6900.0,
                    endSeconds = 7200.0,
                ),
            ),
        )

        val detailSources = coordinator.availableSources(
            itemId = movieRef.id(),
            target = movieTarget,
            runTimeTicks = 72_000_000_000L,
        )!!
        assertTrue(detailSources.all { !it.hasSegments })

        val info = coordinator.playbackInfo(
            itemId = movieRef.id(),
            target = movieTarget,
        )!!
        assertTrue(info.mediaSources.all { !it.hasSegments })
        assertEquals(3, coordinator.probedChapters(movieTarget).size)
        assertEquals(MediaSegmentPage.EMPTY, coordinator.mediaSegments(movieRef.id()))
    }

    @Test
    fun `episode detail and alternate sources reflect segment settings`() = runTest {
        core.sourcesByTarget[episodeTarget] = listOf(
            source(
                id = "ep-1",
                releaseName = "Sample.Show.S01E03.1080p.WEB-DL-GroupA",
                resolution = 1080,
            ),
            source(
                id = "ep-2",
                releaseName = "Sample.Show.S01E03.2160p.WEB-DL-GroupB",
                resolution = 2160,
            ),
        )
        givenPlayableMedia(durationSeconds = 1440.0)

        val cases = listOf(
            FrontendSettings(
                externalSegmentsEnabled = true,
                fallbackOutroEnabled = false,
            ) to true,
            FrontendSettings(
                externalSegmentsEnabled = false,
                fallbackOutroEnabled = true,
            ) to true,
            FrontendSettings(
                externalSegmentsEnabled = false,
                fallbackOutroEnabled = false,
            ) to false,
        )
        for ([settings, expectedHasSegments] in cases) {
            core.frontendSettings = settings

            val detailSources = coordinator.availableSources(
                itemId = episodeRef.id(),
                target = episodeTarget,
                runTimeTicks = 14_400_000_000L,
            )!!
            assertEquals(2, detailSources.size)
            assertTrue(
                actual = detailSources.all { it.hasSegments == expectedHasSegments },
                message = settings.toString(),
            )

            val info = coordinator.playbackInfo(
                itemId = episodeRef.id(),
                target = episodeTarget,
            )!!
            assertEquals(3, info.mediaSources.size)
            assertTrue(
                actual = info.mediaSources.all { it.hasSegments == expectedHasSegments },
                message = settings.toString(),
            )
        }
    }

    private fun givenPlayableMedia(
        durationSeconds: Double,
        chapters: List<MediaChapter> = emptyList(),
    ) {
        val media = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "h264",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "eng",
                ),
            ),
            durationSeconds = durationSeconds,
            chapters = chapters,
        )
        core.probes["stream1"] = media
        core.trackChoices[media] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = null,
        )
    }

    private fun source(
        id: String,
        releaseName: String,
        resolution: Int,
    ): Source = Source(
        id = id,
        releaseName = releaseName,
        sizeBytes = 2_000_000_000L,
        ageDays = 5,
        resolution = resolution,
        previouslyFailed = false,
    )
}
