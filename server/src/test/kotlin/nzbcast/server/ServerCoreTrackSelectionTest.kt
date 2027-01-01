package nzbcast.server

import io.github.carterhudson.usenet.NntpServer
import io.github.carterhudson.usenet.UsenetClient
import io.github.carterhudson.usenet.ktor.StreamRegistry
import kotlinx.coroutines.test.runTest
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.SubtitleSelection
import nzbcast.api.TrackChoice
import nzbcast.api.TrackSelection
import nzbcast.server.access.Access
import nzbcast.server.catalog.CatalogService
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.library.MyListStore
import nzbcast.server.library.ProgressStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelection
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.playback.FFPROBE
import nzbcast.server.playback.MediaProbe
import nzbcast.server.playback.PlaybackService
import nzbcast.server.sources.Language
import nzbcast.server.sources.LanguagePreferences
import nzbcast.server.sources.fakeEngine
import nzbcast.server.sources.fakeSourceService
import nzbcast.server.sources.newznabResults
import nzbcast.server.sources.testDatabase
import nzbcast.shared.playback.PlayTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val STREAM_BASE_URL = "http://127.0.0.1:8700"
private const val SERIES_ID = 42

class ServerCoreTrackSelectionTest {
    private val database = testDatabase()
    private val seriesTracks = SeriesTrackSelectionStore(database)
    private val languages = LanguagePreferences(
        audio = null,
        subtitles = Language.ENGLISH,
        subtitlesAlways = false,
    )
    private val preferences = PlaybackPreferencesStore(initialLanguages = languages)
    private val core = serverCore()
    private val dubWithoutSubtitles = TrackSelection(
        audioLanguage = "eng",
        subtitle = SubtitleSelection.Off,
        playingAudioLanguage = "eng",
        seriesName = "Sample Show",
    )
    private val dualAudio = ProbedMedia(
        container = "matroska,webm",
        video = MediaTrack.Video(
            index = 0,
            codec = "hevc",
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
        subtitles = listOf(
            MediaTrack.Subtitle(
                index = 3,
                codec = "ass",
                language = "eng",
            ),
        ),
        durationSeconds = 1440.0,
    )
    private val originalTracks = TrackChoice(
        audioIndex = 1,
        subtitleIndex = 3,
    )
    private val dubbedTracks = TrackChoice(
        audioIndex = 2,
        subtitleIndex = null,
    )

    @Test
    fun `a track switch on one episode carries to the next until the flags are turned off`() = runTest {
        core.sources(episode(number = 2))
        assertEquals(originalTracks, chooseForNextEpisode())

        core.rememberTrackSelection(
            target = episode(number = 1),
            selection = dubWithoutSubtitles,
        )
        assertEquals(dubbedTracks, chooseForNextEpisode())

        // Subtitles were turned off for the dub, so the original audio still gets them.
        setRemembering(
            audio = false,
            subtitles = true,
        )
        assertEquals(originalTracks, chooseForNextEpisode())

        setRemembering(
            audio = false,
            subtitles = false,
        )
        assertEquals(originalTracks, chooseForNextEpisode())
    }

    @Test
    fun `each flag decides alone whether its track is saved`() = runTest {
        setRemembering(
            audio = false,
            subtitles = false,
        )
        core.rememberTrackSelection(
            target = episode(number = 1),
            selection = dubWithoutSubtitles,
        )
        assertNull(seriesTracks.selectionFor(SERIES_ID))

        setRemembering(
            audio = true,
            subtitles = false,
        )
        core.rememberTrackSelection(
            target = episode(number = 1),
            selection = dubWithoutSubtitles,
        )
        assertEquals(
            expected = SeriesTrackSelection(
                tmdbId = SERIES_ID,
                audioLanguage = "eng",
                subtitle = null,
                subtitleAudioLanguage = null,
                seriesName = "Sample Show",
            ),
            actual = seriesTracks.selectionFor(SERIES_ID),
        )

        setRemembering(
            audio = false,
            subtitles = true,
        )
        core.rememberTrackSelection(
            target = episode(number = 1),
            selection = dubWithoutSubtitles.copy(audioLanguage = "jpn"),
        )
        assertEquals(
            expected = SeriesTrackSelection(
                tmdbId = SERIES_ID,
                audioLanguage = "eng",
                subtitle = SubtitleSelection.Off,
                subtitleAudioLanguage = "eng",
                seriesName = "Sample Show",
            ),
            actual = seriesTracks.selectionFor(SERIES_ID),
        )
    }

    @Test
    fun `audio switch does not rewrite subtitleAudioLanguage when subtitle memory is off`() = runTest {
        core.rememberTrackSelection(
            target = episode(number = 1),
            selection = dubWithoutSubtitles,
        )
        setRemembering(
            audio = true,
            subtitles = false,
        )
        core.rememberTrackSelection(
            target = episode(number = 1),
            selection = TrackSelection(
                audioLanguage = "jpn",
                playingSubtitle = SubtitleSelection.Off,
                seriesName = "Sample Show",
            ),
        )

        assertEquals(
            expected = "eng",
            actual = seriesTracks.selectionFor(SERIES_ID)?.subtitleAudioLanguage,
        )
    }

    @Test
    fun `a movie sharing the series id is never saved`() = runTest {
        core.rememberTrackSelection(
            target = PlayTarget.Movie(tmdbId = SERIES_ID),
            selection = dubWithoutSubtitles,
        )

        assertNull(seriesTracks.selectionFor(SERIES_ID))
    }

    private fun episode(number: Int) = PlayTarget.Episode(
        tmdbId = SERIES_ID,
        season = 1,
        episode = number,
    )

    private suspend fun chooseForNextEpisode(): TrackChoice? = core.chooseTracks(
        target = episode(number = 2),
        media = dualAudio,
    )

    private fun setRemembering(
        audio: Boolean,
        subtitles: Boolean,
    ) = preferences.update(
        languages = languages,
        behavior = PlaybackBehavior(
            rememberAudioSelections = audio,
            rememberSubtitleSelections = subtitles,
        ),
    )

    private fun serverCore(): ServerCore {
        val progress = ProgressStore(database)
        val myList = MyListStore(database)
        val unavailable = UnavailableStore(database)
        val streams = StreamRegistry()
        val showJson = """
            {"id":42,"name":"Sample Show","original_language":"ja","genres":[],
             "external_ids":{"tvdb_id":99},"seasons":[{"season_number":1,"name":"Season 1","episode_count":12}]}
        """.trimIndent()
        val sources = fakeSourceService { url ->
            when (url.encodedPath) {
                "/api" -> newznabResults("Sample.Show.S01E02.1080p.WEB-GroupA")
                "/3/tv/42" -> showJson
                else -> null
            }
        }
        val tmdb = TmdbClient(
            TmdbClient.httpClient(
                readToken = "token",
                engine = fakeEngine { null },
            ),
        )

        return ServerCore(
            catalog = CatalogService(
                tmdb = tmdb,
                omdb = null,
                progress = progress,
                myList = myList,
                unavailable = unavailable,
            ),
            progress = progress,
            myList = myList,
            playback = PlaybackService(
                sources = sources,
                languages = preferences::languages,
                usenet = UsenetClient(
                    NntpServer(
                        host = "127.0.0.1",
                        port = 9,
                        tls = false,
                        connections = 1,
                    ),
                ),
                streams = streams,
                streamBaseUrl = STREAM_BASE_URL,
                usenetServers = 1,
                unavailable = unavailable,
                behavior = preferences::behavior,
                seriesTracks = seriesTracks,
            ),
            sources = sources,
            seriesReleaseGroups = SeriesReleaseGroupStore(database),
            streams = streams,
            mediaProbe = MediaProbe(
                streams = streams,
                streamBaseUrl = STREAM_BASE_URL,
                ffprobeCommand = FFPROBE,
            ),
            access = Access(
                password = null,
                secret = ByteArray(32),
            ),
            playbackPreferences = preferences,
            seriesTracks = seriesTracks,
        )
    }
}
