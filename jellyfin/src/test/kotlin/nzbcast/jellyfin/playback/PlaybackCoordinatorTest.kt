package nzbcast.jellyfin.playback

import kotlinx.coroutines.test.runTest
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import nzbcast.api.TrackChoice
import nzbcast.api.TrackSelection
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.id
import nzbcast.jellyfin.playback.segments.MediaSegmentPage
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
    private val episode: PlayTarget = PlayTarget.Episode(
        tmdbId = 42,
        season = 1,
        episode = 1,
    )
    private val episodeItemId = ItemRef.Episode(
        tmdbId = 42,
        season = 1,
        episode = 1,
    ).id()
    private val tracks = TrackChoice(
        audioIndex = 1,
        subtitleIndex = null,
    )

    @Test
    fun `a title keeps its release until playback stops`() = runTest {
        val first = coordinator.ensureStream(movie)

        assertEquals(first, coordinator.ensureStream(movie))
        assertEquals(1, core.plays.size)

        sessions.forget(movie)
        coordinator.ensureStream(movie)

        assertEquals(2, core.plays.size)
    }

    @Test
    fun `a resume asks first for the release its position was saved on`() = runTest {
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
    fun `an episode other than the one to resume asks for no release in particular`() = runTest {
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
    fun `active stream caches title summary across reads and replacements`() = runTest {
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
    fun `replace keeps a newer stream when called with a stale failed stream id`() = runTest {
        val first = coordinator.ensureStream(movie)
        val replaced = coordinator.replace(
            target = movie,
            failedStreamId = "stale-id",
        )

        assertEquals(first, replaced)
        assertEquals(1, core.plays.size)
    }

    @Test
    fun `playable passes over releases it cannot read or that lack the tracks wanted`() = runTest {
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
    fun `playable gives up after five replacements`() = runTest {
        assertNull(coordinator.playable(movie))

        assertEquals(6, core.plays.size)
    }

    @Test
    fun `playable marks no release failed when ffprobe is unusable`() = runTest {
        core.ffprobeWorks = false

        assertNull(coordinator.playable(movie))

        assertEquals(listOf(null), core.plays.map { it.failedSourceId })
    }

    @Test
    fun `playable keeps the same release once ffprobe works again`() = runTest {
        val wanted = media(durationSeconds = 200.0)
        core.probes["stream1"] = wanted
        core.trackChoices[wanted] = tracks
        core.ffprobeWorks = false
        coordinator.playable(movie)

        core.ffprobeWorks = true

        assertEquals("stream1", coordinator.playable(movie)?.streamId)
        assertEquals(1, core.plays.size)
    }

    @Test
    fun `a chosen source neither plays nor is replaced when ffprobe is unusable`() = runTest {
        core.sourcesByTarget[movie] = listOf(
            source(
                id = "source1",
                name = "Sample.Movie.1080p.GroupA",
                sizeBytes = 4_000_000_000L,
                releaseGroup = "GroupA",
            ),
        )
        val chosen = assertNotNull(
            coordinator.availableSources(
                itemId = movieItemId,
                target = movie,
                runTimeTicks = null,
            ),
        ).single()
        core.ffprobeWorks = false

        assertNull(
            coordinator.playbackInfo(
                itemId = movieItemId,
                target = movie,
                requestedMediaSourceId = chosen.id,
            ),
        )

        assertEquals(listOf<String?>("source1"), core.plays.map { it.sourceId })
        assertEquals(listOf(null), core.plays.map { it.failedSourceId })
    }

    @Test
    fun `progress and skip segments are left alone when ffprobe is unusable`() = runTest {
        coordinator.ensureStream(episode)
        core.ffprobeWorks = false

        coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                positionTicks = 10_000_000L,
            ),
        )

        assertTrue(core.progressReports.isEmpty())
        assertEquals(MediaSegmentPage.EMPTY, coordinator.mediaSegments(episodeItemId))
    }

    @Test
    fun `playbackInfo returns active probed release first followed by unprobed non-failed alternates`() = runTest {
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
    fun `playbackInfo switches to an explicitly requested alternate source and keeps ids stable`() = runTest {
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
    fun `explicitly requested source fails cleanly without falling back when unplayable`() = runTest {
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
    fun `availableSources caps at top five non-failed releases with compact labels`() = runTest {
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

    @Test
    fun `recordProgress remembers episode track switches only when they diverge from initial tracks`() = runTest {
        core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 42,
            name = "Sample Anime",
        )
        val probed = media(
            durationSeconds = 1440.0,
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
                MediaTrack.Audio(
                    index = 2,
                    codec = "aac",
                    language = "eng",
                ),
            ),
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "ass",
                    language = "eng",
                    title = "English (Full)",
                ),
                MediaTrack.Subtitle(
                    index = 11,
                    codec = "ass",
                    language = "eng",
                    title = "Signs & Songs",
                    forced = true,
                ),
            ),
        )
        core.probes["stream1"] = probed
        core.trackChoices[probed] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = 10,
        )

        assertNotNull(
            coordinator.playbackInfo(
                itemId = episodeItemId,
                target = episode,
            ),
        )

        // Initial playback report matching chosen tracks does not pin the series.
        coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                positionTicks = 10_000_000L,
                audioStreamIndex = 1,
                subtitleStreamIndex = 10,
            ),
        )
        assertTrue(core.rememberedTracks.isEmpty())

        // Switching to English dub and subtitles off records both changes once.
        coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                positionTicks = 20_000_000L,
                audioStreamIndex = 2,
                subtitleStreamIndex = -1,
            ),
        )
        assertEquals(
            expected = listOf(
                episode to TrackSelection(
                    audioLanguage = "eng",
                    subtitle = SubtitleSelection.Off,
                    playingAudioLanguage = "eng",
                    playingSubtitle = SubtitleSelection.Off,
                    seriesName = "Sample Anime",
                ),
            ),
            actual = core.rememberedTracks,
        )

        // Repeated progress ticks with the same tracks do not re-record.
        coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                positionTicks = 30_000_000L,
                audioStreamIndex = 2,
                subtitleStreamIndex = -1,
            ),
        )
        assertEquals(1, core.rememberedTracks.size)

        // Switching subtitles to forced Signs & Songs records only the subtitle change.
        coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                positionTicks = 40_000_000L,
                audioStreamIndex = 2,
                subtitleStreamIndex = 11,
            ),
        )
        assertEquals(
            expected = episode to TrackSelection(
                audioLanguage = null,
                subtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.FORCED,
                ),
                playingAudioLanguage = "eng",
                playingSubtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.FORCED,
                ),
                seriesName = "Sample Anime",
            ),
            actual = core.rememberedTracks.last(),
        )
    }

    @Test
    fun `a late report from the release just left is not a track switch`() = runTest {
        val episode = PlayTarget.Episode(
            tmdbId = 42,
            season = 1,
            episode = 1,
        )
        val episodeItemId = ItemRef.Episode(
            tmdbId = 42,
            season = 1,
            episode = 1,
        ).id()
        val probed = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf("jpn", "eng").mapIndexed { index, language ->
                MediaTrack.Audio(
                    index = index + 1,
                    codec = "aac",
                    language = language,
                )
            },
            durationSeconds = 1440.0,
        )
        core.sourcesByTarget[episode] = listOf("source1", "source2").map { id ->
            source(
                id = id,
                name = "Sample.Show.S01E01.1080p.$id",
                sizeBytes = 1_000_000_000L,
            )
        }
        core.probes["stream1"] = probed
        core.probes["stream2"] = probed
        core.trackChoices[probed] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = null,
        )
        val [current, alternate] = assertNotNull(
            coordinator.playbackInfo(
                itemId = episodeItemId,
                target = episode,
            ),
        ).mediaSources
        assertNotNull(
            coordinator.playbackInfo(
                itemId = episodeItemId,
                target = episode,
                requestedMediaSourceId = alternate.id,
            ),
        )
        suspend fun reportEnglishFrom(mediaSourceId: String) = coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                mediaSourceId = mediaSourceId,
                audioStreamIndex = 2,
            ),
        )

        reportEnglishFrom(current.id)
        assertTrue(core.rememberedTracks.isEmpty())

        reportEnglishFrom(alternate.id)
        assertEquals("eng", core.rememberedTracks.single().second.audioLanguage)
    }

    @Test
    fun `recordProgress ignores track switches on movies`() = runTest {
        val probed = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "h264",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
                MediaTrack.Audio(
                    index = 2,
                    codec = "aac",
                    language = "eng",
                ),
            ),
            durationSeconds = 5400.0,
        )
        core.probes["stream1"] = probed
        core.trackChoices[probed] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = null,
        )

        assertNotNull(
            coordinator.playbackInfo(
                itemId = movieItemId,
                target = movie,
            ),
        )
        coordinator.recordProgress(
            PlaybackProgressInfo(
                itemId = movieItemId,
                positionTicks = 10_000_000L,
                audioStreamIndex = 2,
                subtitleStreamIndex = -1,
            ),
        )

        assertTrue(core.rememberedTracks.isEmpty())
    }

    @Test
    fun `two clients on the same episode keep separate track baselines`() = runTest {
        val probed = dualAudioMedia()
        core.probes["stream1"] = probed
        core.trackChoices[probed] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = null,
        )

        assertNotNull(
            coordinator.playbackInfo(
                itemId = episodeItemId,
                target = episode,
                clientKey = "tv",
            ),
        )
        assertNotNull(
            coordinator.playbackInfo(
                itemId = episodeItemId,
                target = episode,
                clientKey = "phone",
            ),
        )

        // Phone switches to English; TV continues reporting Japanese without triggering another switch.
        coordinator.recordProgress(
            report = PlaybackProgressInfo(
                itemId = episodeItemId,
                audioStreamIndex = 2,
            ),
            clientKey = "phone",
        )
        coordinator.recordProgress(
            report = PlaybackProgressInfo(
                itemId = episodeItemId,
                audioStreamIndex = 1,
            ),
            clientKey = "tv",
        )

        assertEquals(
            expected = listOf("eng"),
            actual = core.rememberedTracks.map { it.second.audioLanguage },
        )
    }

    @Test
    fun `stream opened without PlaybackInfo seeds baseline on first report and saves later switch`() = runTest {
        val probed = media(
            durationSeconds = 1440.0,
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
                MediaTrack.Audio(
                    index = 2,
                    codec = "aac",
                    language = "eng",
                ),
                MediaTrack.Audio(
                    index = 3,
                    codec = "aac",
                    language = "eng",
                    title = "Commentary",
                    commentary = true,
                ),
            ),
        )
        core.probes["stream1"] = probed
        assertNotNull(coordinator.ensureStream(episode))

        // First report seeds the baseline without saving.
        coordinator.recordProgress(
            report = PlaybackProgressInfo(
                itemId = episodeItemId,
                audioStreamIndex = 1,
            ),
            clientKey = "tv",
        )
        assertTrue(core.rememberedTracks.isEmpty())

        // Switching to a commentary track is ignored.
        coordinator.recordProgress(
            report = PlaybackProgressInfo(
                itemId = episodeItemId,
                audioStreamIndex = 3,
            ),
            clientKey = "tv",
        )
        assertTrue(core.rememberedTracks.isEmpty())

        // Switching to normal English dub is saved.
        coordinator.recordProgress(
            report = PlaybackProgressInfo(
                itemId = episodeItemId,
                audioStreamIndex = 2,
            ),
            clientKey = "tv",
        )
        assertEquals(
            expected = listOf("eng"),
            actual = core.rememberedTracks.map { it.second.audioLanguage },
        )
    }

    @Test
    fun `track memory failure never drops watch progress or active stream cleanup on stop`() = runTest {
        core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 42,
            name = "Sample Show",
        )
        val probed = dualAudioMedia()
        core.probes["stream1"] = probed
        core.trackChoices[probed] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = null,
        )
        core.failRememberTrackSelection = true

        assertNotNull(
            coordinator.playbackInfo(
                itemId = episodeItemId,
                target = episode,
            ),
        )
        coordinator.stop(
            PlaybackProgressInfo(
                itemId = episodeItemId,
                positionTicks = 50_000_000L,
                audioStreamIndex = 2,
            ),
        )

        assertEquals(1, core.progressReports.size)
        assertNull(sessions.active(episode))
    }

    private fun dualAudioMedia(durationSeconds: Double = 1440.0) = media(
        durationSeconds = durationSeconds,
        audio = listOf(
            MediaTrack.Audio(
                index = 1,
                codec = "aac",
                language = "jpn",
            ),
            MediaTrack.Audio(
                index = 2,
                codec = "aac",
                language = "eng",
            ),
        ),
    )

    private fun media(
        durationSeconds: Double,
        audio: List<MediaTrack.Audio> = emptyList(),
        subtitles: List<MediaTrack.Subtitle> = emptyList(),
    ) = ProbedMedia(
        container = "matroska,webm",
        video = MediaTrack.Video(
            index = 0,
            codec = "h264",
        ),
        audio = audio,
        subtitles = subtitles,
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
