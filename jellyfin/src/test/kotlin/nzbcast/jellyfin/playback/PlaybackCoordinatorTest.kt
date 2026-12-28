package nzbcast.jellyfin.playback

import kotlinx.coroutines.runBlocking
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.id
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.library.ResumePoint
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackCoordinatorTest {
    private val core = FakeCore()
    private var idCounter = 0
    private val sessions = PlaybackSessions(
        core = core,
        nextId = { "ms-${++idCounter}" },
    )
    private val coordinator = PlaybackCoordinator(
        core = core,
        sessions = sessions,
    )
    private val movie = PlayTarget.Movie(3)
    private val movieItemId = ItemRef.Movie(3).id()
    private val tracks = TrackChoice(
        audioIndex = 1,
        subtitleIndex = null,
    )

    @Test
    fun `a title keeps its release until playback stops`() = runBlocking {
        val first = coordinator.ensureStream(movie)

        assertEquals(first, coordinator.ensureStream(movie))
        assertEquals(1, core.plays.size)

        sessions.forget(movie)
        coordinator.ensureStream(movie)

        assertEquals(2, core.plays.size)
    }

    @Test
    fun `a resume asks first for the release its position was saved on`() = runBlocking {
        core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 3,
            resume = ResumePoint(
                target = movie,
                positionSeconds = 600.0,
                sourceId = "release-a",
            ),
        )
        coordinator.ensureStream(movie)

        assertEquals("release-a", core.plays.single().preferredSourceId)
    }

    @Test
    fun `an episode other than the one to resume asks for no release in particular`() = runBlocking {
        core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 1,
            resume = ResumePoint(
                target = PlayTarget.Episode(
                    tmdbId = 1,
                    season = 1,
                    episode = 2,
                ),
                positionSeconds = 600.0,
                sourceId = "release-a",
            ),
        )
        coordinator.ensureStream(
            PlayTarget.Episode(
                tmdbId = 1,
                season = 1,
                episode = 1,
            ),
        )

        assertNull(core.plays.single().preferredSourceId)
    }

    @Test
    fun `active stream caches title summary across reads and replacements`() = runBlocking {
        val detail = core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 3,
        )
        coordinator.ensureStream(movie)

        assertEquals(1, core.detailCalls.size)

        assertEquals(detail.summary, sessions.active(movie)?.title)
        assertEquals("Release 1", sessions.active(movie)?.releaseName)
        assertEquals(1, core.detailCalls.size)

        coordinator.replace(movie)

        assertEquals(detail.summary, sessions.active(movie)?.title)
        assertEquals("Release 2", sessions.active(movie)?.releaseName)
        assertEquals(1, core.detailCalls.size)
    }

    @Test
    fun `replace keeps a newer stream when called with a stale failed stream id`() = runBlocking {
        val first = coordinator.ensureStream(movie)
        val replaced = coordinator.replace(
            target = movie,
            failedStreamId = "stale-id",
        )

        assertEquals(first, replaced)
        assertEquals(1, core.plays.size)
    }

    @Test
    fun `playable passes over releases it cannot read or that lack the tracks wanted`() = runBlocking {
        val lacking = media(durationSeconds = 100.0)
        val wanted = media(durationSeconds = 200.0)
        core.probes["stream2"] = lacking
        core.probes["stream3"] = wanted
        core.trackChoices[wanted] = tracks

        assertEquals(
            expected = PlayableRelease(
                streamId = "stream3",
                sourceId = "source3",
                mediaSourceId = "ms-3",
                name = "Release 3",
                media = wanted,
                tracks = tracks,
            ),
            actual = coordinator.playable(movie),
        )
        assertEquals(listOf(null, "source1", "source2"), core.plays.map { it.failedSourceId })
    }

    @Test
    fun `playable gives up after five replacements`() = runBlocking {
        assertNull(coordinator.playable(movie))

        assertEquals(6, core.plays.size)
    }

    @Test
    fun `playbackInfo returns active probed release first followed by unprobed non-failed alternates`() = runBlocking {
        val probed = media(durationSeconds = 3600.0)
        core.probes["stream1"] = probed
        core.trackChoices[probed] = tracks
        core.sourcesByTarget[movie] = listOf(
            source(
                id = "source1",
                name = "Sample.Movie.2160p-GroupA",
                sizeBytes = 8_000_000_000L,
                releaseGroup = "GroupA",
            ),
            source(
                id = "source2",
                name = "Sample.Movie.1080p-GroupB",
                sizeBytes = 4_000_000_000L,
                releaseGroup = "GroupB",
            ),
            source(
                id = "source3",
                name = "Sample.Movie.Dead-GroupC",
                sizeBytes = 3_000_000_000L,
                releaseGroup = "GroupC",
                failed = true,
            ),
        )

        val response = assertNotNull(
            coordinator.playbackInfo(
                itemId = movieItemId,
                target = movie,
            ),
        )

        assertEquals(2, response.mediaSources.size)
        assertEquals("Release 1", response.mediaSources[0].name)
        assertTrue(response.mediaSources[0].mediaStreams.isNotEmpty())
        assertEquals("1080p · 4.0 GB · GroupB", response.mediaSources[1].name)
        assertEquals(4_000_000_000L, response.mediaSources[1].size)
        assertTrue(response.mediaSources[1].mediaStreams.isEmpty())
    }

    @Test
    fun `playbackInfo switches to an explicitly requested alternate source and keeps ids stable`() = runBlocking {
        val probed1 = media(durationSeconds = 3600.0)
        val probed2 = media(durationSeconds = 3610.0)
        core.probes["stream1"] = probed1
        core.probes["stream2"] = probed2
        core.trackChoices[probed1] = tracks
        core.trackChoices[probed2] = tracks
        core.sourcesByTarget[movie] = listOf(
            source(
                id = "source1",
                name = "Sample.Movie.2160p.GroupA",
                sizeBytes = 8_000_000_000L,
                releaseGroup = "GroupA",
            ),
            source(
                id = "source2",
                name = "Sample.Movie.1080p.GroupB",
                sizeBytes = 4_000_000_000L,
                releaseGroup = "GroupB",
            ),
        )

        val initial = assertNotNull(
            coordinator.playbackInfo(
                itemId = movieItemId,
                target = movie,
            ),
        )
        val alternateId = initial.mediaSources[1].id

        val switched = assertNotNull(
            coordinator.playbackInfo(
                itemId = movieItemId,
                target = movie,
                requestedMediaSourceId = alternateId,
            ),
        )

        assertEquals(alternateId, switched.mediaSources[0].id)
        assertEquals("1080p · 4.0 GB · GroupB", switched.mediaSources[0].name)
        assertEquals("source2", core.plays.last().sourceId)
        assertEquals(initial.mediaSources[0].id, switched.mediaSources[1].id)
        assertNotEquals(initial.playSessionId, switched.playSessionId)
        assertTrue(sessions.hasActiveStream(movie, alternateId))
    }

    @Test
    fun `explicitly requested source fails cleanly without falling back when unplayable`() = runBlocking {
        core.sourcesByTarget[movie] = listOf(
            source(id = "source1", name = "Sample.Movie.2160p.GroupA", sizeBytes = 8_000_000_000L),
            source(id = "source2", name = "Sample.Movie.1080p.GroupB", sizeBytes = 4_000_000_000L),
        )
        core.unplayableSources += "source2"

        val registered = sessions.registerSources(
            target = movie,
            sources = core.sourcesByTarget.getValue(movie),
        )
        val brokenId = registered[1].first

        val response = coordinator.playbackInfo(
            itemId = movieItemId,
            target = movie,
            requestedMediaSourceId = brokenId,
        )

        assertNull(response)
        assertEquals(1, core.plays.size)
        assertEquals("source2", core.plays.single().sourceId)
    }

    @Test
    fun `availableSources caps at top five non-failed releases with compact labels`() = runBlocking {
        core.sourcesByTarget[movie] = (1..7).map { index ->
            source(
                id = "source$index",
                name = "Sample.Movie.1080p-Group$index",
                sizeBytes = index * 1_000_000_000L,
                releaseGroup = "Group$index",
            )
        }

        val available = assertNotNull(
            coordinator.availableSources(
                itemId = movieItemId,
                target = movie,
                runTimeTicks = null,
            ),
        )

        assertEquals(5, available.size)
        assertEquals("1080p · 1.0 GB · Group1", available.first().name)
        assertEquals("1080p · 5.0 GB · Group5", available.last().name)
    }

    private fun media(durationSeconds: Double) = ProbedMedia(
        container = "matroska,webm",
        video = MediaTrack.Video(
            index = 0,
            codec = "h264",
        ),
        audio = emptyList(),
        durationSeconds = durationSeconds,
    )

    private fun source(
        id: String,
        name: String,
        sizeBytes: Long,
        releaseGroup: String? = null,
        failed: Boolean = false,
    ) = Source(
        id = id,
        releaseName = name,
        sizeBytes = sizeBytes,
        ageDays = 10,
        resolution = 1080,
        releaseGroup = releaseGroup,
        previouslyFailed = failed,
    )
}
