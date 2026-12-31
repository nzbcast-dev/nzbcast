package nzbcast.server.catalog

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import nzbcast.api.Outcome
import nzbcast.server.EpisodeNumber
import nzbcast.server.UpstreamService
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.LibraryDatabase
import nzbcast.server.library.MyListStore
import nzbcast.server.library.ProgressStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.playback.segments.SegmentLookupService
import nzbcast.server.sources.NewznabClient
import nzbcast.server.sources.SourceService
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.library.SeriesWatchedChange
import nzbcast.shared.playback.PlayTarget
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimeSeasonResolverTest {
    @Test
    fun `makes no TMDB calls when disabled`() = runTest {
        var calls = 0
        val tmdb = seasonalAnimeTmdb(onCall = { calls++ })
        val resolver = AnimeSeasonResolver(
            tmdb = tmdb,
            enabled = false,
        )

        assertNull(assertIs<LayoutLookup.Ready>(resolver.lookup(100)).layout)
        assertEquals(
            expected = PlayTarget.Episode(
                tmdbId = 100,
                season = 2,
                episode = 1,
            ),
            actual = resolver.toTmdbOrNull(
                PlayTarget.Episode(
                    tmdbId = 100,
                    season = 2,
                    episode = 1,
                ),
            ),
        )
        assertEquals(
            expected = 0,
            actual = calls,
        )
    }

    @Test
    fun `returns Failed on first lookup error so writes do not fall back to identity`() = runTest {
        val tmdb = seasonalAnimeTmdb(failGroups = { true })
        val resolver = AnimeSeasonResolver(
            tmdb = tmdb,
            enabled = true,
        )

        assertIs<LayoutLookup.Failed>(resolver.lookup(100))
        assertNull(
            resolver.toTmdbOrNull(
                PlayTarget.Episode(
                    tmdbId = 100,
                    season = 2,
                    episode = 1,
                ),
            ),
        )
    }

    @Test
    fun `caches layout and serves last known layout when refresh fails after TTL`() = runTest {
        var calls = 0
        var failGroups = false
        var now = Instant.parse("2026-01-01T00:00:00Z")
        val tmdb = seasonalAnimeTmdb(
            onCall = { calls++ },
            failGroups = { failGroups },
        )
        val resolver = AnimeSeasonResolver(
            tmdb = tmdb,
            enabled = true,
            clock = { now },
        )

        val first = assertNotNull(assertIs<LayoutLookup.Ready>(resolver.lookup(100)).layout)
        val second = assertNotNull(assertIs<LayoutLookup.Ready>(resolver.lookup(100)).layout)
        assertEquals(
            expected = first.seasons,
            actual = second.seasons,
        )
        assertEquals(
            expected = PlayTarget.Episode(
                tmdbId = 100,
                season = 1,
                episode = 3,
            ),
            actual = resolver.toTmdbOrNull(
                PlayTarget.Episode(
                    tmdbId = 100,
                    season = 2,
                    episode = 1,
                ),
            ),
        )
        assertEquals(
            expected = 3,
            actual = calls,
        )

        now = now.plusSeconds(7 * 3600L)
        failGroups = true
        val stale = assertNotNull(assertIs<LayoutLookup.Ready>(resolver.lookup(100)).layout)
        assertEquals(
            expected = first.seasons,
            actual = stale.seasons,
        )
    }

    @Test
    fun `catalog maps TMDB progress and unavailable marks onto seasonal seasons and unmarks one season cleanly`() =
        runTest {
            val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
            val progress = ProgressStore(database)
            val unavailable = UnavailableStore(database)
            val title = TitleSummary(
                tmdbId = 100,
                type = MediaType.SHOW,
                name = "Sample Anime",
                year = null,
                posterUrl = null,
            )
            progress.record(
                ProgressReport(
                    target = PlayTarget.Episode(
                        tmdbId = 100,
                        season = 1,
                        episode = 1,
                    ),
                    title = title,
                    positionSeconds = 1400.0,
                    durationSeconds = 1440.0,
                ),
            )
            progress.record(
                ProgressReport(
                    target = PlayTarget.Episode(
                        tmdbId = 100,
                        season = 1,
                        episode = 2,
                    ),
                    title = title,
                    positionSeconds = 1400.0,
                    durationSeconds = 1440.0,
                ),
            )
            unavailable.mark(
                PlayTarget.Episode(
                    tmdbId = 100,
                    season = 1,
                    episode = 3,
                ),
            )

            val tmdb = seasonalAnimeTmdb()
            val resolver = AnimeSeasonResolver(
                tmdb = tmdb,
                enabled = true,
            )
            val catalog = CatalogService(
                tmdb = tmdb,
                omdb = null,
                progress = progress,
                myList = MyListStore(database),
                unavailable = unavailable,
                animeSeasons = resolver,
            )

            val detail = assertIs<Outcome.Ok<TitleDetail>>(
                catalog.detail(
                    type = MediaType.SHOW,
                    tmdbId = 100,
                ),
            ).value
            assertEquals(
                expected = listOf(2, 0),
                actual = detail.seasons.filter { it.number > 0 }.map { it.watchedEpisodeCount },
            )
            assertEquals(
                expected = PlayTarget.Episode(
                    tmdbId = 100,
                    season = 2,
                    episode = 1,
                ),
                actual = detail.resume?.target,
            )

            val seasonTwo = assertIs<Outcome.Ok<List<EpisodeSummary>>>(
                catalog.episodes(
                    showId = 100,
                    season = 2,
                ),
            ).value
            assertTrue(seasonTwo[0].unavailable)
            assertFalse(seasonTwo[1].unavailable)

            assertIs<Outcome.Ok<Unit>>(
                catalog.setSeriesWatched(
                    SeriesWatchedChange(
                        title = title,
                        season = 2,
                        watched = true,
                    ),
                ),
            )
            assertEquals(
                expected = setOf(
                    EpisodeNumber(
                        season = 1,
                        episode = 1,
                    ),
                    EpisodeNumber(
                        season = 1,
                        episode = 2,
                    ),
                    EpisodeNumber(
                        season = 1,
                        episode = 3,
                    ),
                    EpisodeNumber(
                        season = 1,
                        episode = 4,
                    ),
                ),
                actual = progress.allEpisodeProgress(100).keys,
            )

            assertIs<Outcome.Ok<Unit>>(
                catalog.setSeriesWatched(
                    SeriesWatchedChange(
                        title = title,
                        season = 1,
                        watched = false,
                    ),
                ),
            )
            assertEquals(
                expected = setOf(
                    EpisodeNumber(
                        season = 1,
                        episode = 3,
                    ),
                    EpisodeNumber(
                        season = 1,
                        episode = 4,
                    ),
                ),
                actual = progress.allEpisodeProgress(100).keys,
            )
        }

    @Test
    fun `source service searches both TMDB and seasonal numbers and uses TMDB absolute episode`() = runTest {
        val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
        val tmdb = seasonalAnimeTmdb()
        val resolver = AnimeSeasonResolver(
            tmdb = tmdb,
            enabled = true,
        )
        val requestedQueries = mutableListOf<String>()
        val indexer = NewznabClient(
            http = HttpClient(
                MockEngine { request ->
                    requestedQueries += request.url.encodedQuery
                    respond(
                        content = """{"channel":{"item":[]}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            name = HttpHeaders.ContentType,
                            value = "application/json",
                        ),
                    )
                },
            ),
            baseUrl = "https://indexer.example",
            apiKey = "key",
        )
        val sources = SourceService(
            tmdb = tmdb,
            indexers = listOf(indexer),
            language = { null },
            failedReleases = FailedReleaseStore(database),
            seriesReleaseGroups = SeriesReleaseGroupStore(database),
            animeSeasons = resolver,
        )

        sources.sources(
            PlayTarget.Episode(
                tmdbId = 100,
                season = 2,
                episode = 1,
            ),
        )

        assertTrue(requestedQueries.any { "season=1" in it && "ep=3" in it })
        assertTrue(requestedQueries.any { "season=2" in it && "ep=1" in it })
        assertTrue(requestedQueries.any { "q=Sample+Anime+3" in it })
    }

    @Test
    fun `source service returns TMDB unavailable when first seasonal layout lookup fails`() = runTest {
        val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
        val tmdb = seasonalAnimeTmdb(failGroups = { true })
        val resolver = AnimeSeasonResolver(
            tmdb = tmdb,
            enabled = true,
        )
        var indexerCalls = 0
        val indexer = NewznabClient(
            http = HttpClient(
                MockEngine {
                    indexerCalls++
                    respond(
                        content = """{"channel":{"item":[]}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            name = HttpHeaders.ContentType,
                            value = "application/json",
                        ),
                    )
                },
            ),
            baseUrl = "https://indexer.example",
            apiKey = "key",
        )
        val sources = SourceService(
            tmdb = tmdb,
            indexers = listOf(indexer),
            language = { null },
            failedReleases = FailedReleaseStore(database),
            seriesReleaseGroups = SeriesReleaseGroupStore(database),
            animeSeasons = resolver,
        )

        val outcome = sources.sources(
            PlayTarget.Episode(
                tmdbId = 100,
                season = 2,
                episode = 1,
            ),
        )

        assertEquals(
            expected = UpstreamService.TMDB,
            actual = assertIs<Outcome.Unavailable>(outcome).service,
        )
        assertEquals(
            expected = 0,
            actual = indexerCalls,
        )
    }

    @Test
    fun `segment lookup translates presented episode to TMDB target before querying`() = runTest {
        val queriedUrls = mutableListOf<String>()
        val http = HttpClient(
            MockEngine { request ->
                queriedUrls += request.url.toString()
                respond(
                    content = """{"intro":{"start_sec":10.0,"end_sec":100.0},"outro":null,"recap":null}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = "application/json",
                    ),
                )
            },
        )
        val lookup = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = true,
                    imdbId = "tt1234567",
                )
            },
            http = http,
            toTmdbEpisode = { episode ->
                episode.copy(
                    season = 1,
                    episode = 3,
                )
            },
        )

        val segments = lookup.segments(
            episode = PlayTarget.Episode(
                tmdbId = 100,
                season = 2,
                episode = 1,
            ),
            durationSeconds = 1440.0,
        )

        assertEquals(
            expected = 1,
            actual = segments.size,
        )
        assertTrue(queriedUrls.first().contains("season=1") && queriedUrls.first().contains("episode=3"))
    }

    private fun seasonalAnimeTmdb(
        onCall: () -> Unit = {},
        failGroups: () -> Boolean = { false },
    ): TmdbClient = TmdbClient(
        TmdbClient.httpClient(
            readToken = "token",
            engine = MockEngine { request ->
                onCall()
                val [status, content] = when (request.url.encodedPath) {
                    "/3/tv/100" -> HttpStatusCode.OK to SHOW_JSON
                    "/3/tv/100/episode_groups" -> if (failGroups()) {
                        HttpStatusCode.InternalServerError to """{"status_message":"boom"}"""
                    } else {
                        HttpStatusCode.OK to GROUPS_JSON
                    }
                    "/3/tv/episode_group/grp-1" -> HttpStatusCode.OK to GROUP_DETAIL_JSON
                    else -> error("Unexpected path: ${request.url.encodedPath}")
                }
                respond(
                    content = content,
                    status = status,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = "application/json",
                    ),
                )
            },
        ),
    )

    companion object {
        private const val SHOW_JSON = """
            {
              "id": 100,
              "name": "Sample Anime",
              "original_language": "ja",
              "genres": [{"id": 16, "name": "Animation"}],
              "external_ids": {"tvdb_id": 9001},
              "seasons": [
                {"season_number": 1, "name": "Season 1", "episode_count": 4}
              ]
            }
        """

        private const val GROUPS_JSON = """
            {
              "results": [
                {"id": "grp-1", "name": "TV", "type": 7}
              ]
            }
        """

        private const val GROUP_DETAIL_JSON = """
            {
              "id": "grp-1",
              "name": "TV",
              "type": 7,
              "groups": [
                {
                  "name": "Season 1",
                  "order": 1,
                  "episodes": [
                    {"order": 0, "season_number": 1, "episode_number": 1, "name": "Ep 1"},
                    {"order": 1, "season_number": 1, "episode_number": 2, "name": "Ep 2"}
                  ]
                },
                {
                  "name": "Season 2",
                  "order": 2,
                  "episodes": [
                    {"order": 0, "season_number": 1, "episode_number": 3, "name": "Ep 3"},
                    {"order": 1, "season_number": 1, "episode_number": 4, "name": "Ep 4"}
                  ]
                }
              ]
            }
        """
    }
}
