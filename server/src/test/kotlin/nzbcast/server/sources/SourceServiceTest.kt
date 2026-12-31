package nzbcast.server.sources

import io.ktor.http.Url
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import nzbcast.api.Outcome
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.stats.IndexerHealth
import nzbcast.server.stats.StatsCollector
import nzbcast.server.stats.searchStats
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SourceServiceTest {
    private val movie = PlayTarget.Movie(1)

    private val movieDetail = """{"id":1,"original_language":"ja","external_ids":{"imdb_id":"tt1"}}"""

    @Test
    fun `a TMDB failure is reported as TMDB`() = runTest {
        val service = fakeSourceService { url -> newznabResults("Movie.2020.1080p").takeIf { url.isIndexer() } }

        assertEquals(
            expected = "TMDB",
            actual = assertIs<Outcome.Unavailable>(service.sources(movie)).service,
        )
    }

    @Test
    fun `an indexer failure hides the API key in the unavailable reason`() = runTest {
        val service = fakeSourceService(indexerApiKey = "secret-indexer-key") { url ->
            if (url.isIndexer()) null else movieDetail
        }

        val unavailable = assertIs<Outcome.Unavailable>(service.sources(movie))
        assertEquals(
            expected = "Indexer",
            actual = unavailable.service,
        )
        assertTrue("apikey=***" in unavailable.reason)
        assertFalse("secret-indexer-key" in unavailable.reason)
    }

    @Test
    fun `a repeated search counts as a cache hit without another indexer query`() = runTest {
        val stats = StatsCollector()
        val service = fakeSourceService(stats = stats) { url ->
            if (url.isIndexer()) newznabResults("Movie.2020.1080p") else movieDetail
        }

        service.sources(movie)
        service.sources(movie)

        val search = stats.searchStats()
        assertEquals(
            expected = 2L,
            actual = search.totalRequests,
        )
        assertEquals(
            expected = 1L,
            actual = search.cacheHits,
        )
        assertEquals(
            expected = 1L,
            actual = search.indexers.single().queries,
        )
    }

    @Test
    fun `a failed indexer query is counted as a failure`() = runTest {
        val stats = StatsCollector()
        val service = fakeSourceService(stats = stats) { url -> if (url.isIndexer()) null else movieDetail }

        service.sources(movie)

        val search = stats.searchStats()
        assertEquals(
            expected = 0L,
            actual = search.cacheHits,
        )
        assertEquals(
            expected = 1L,
            actual = search.indexers.single().failures,
        )
        assertEquals(
            expected = IndexerHealth.FAILED,
            actual = search.indexers.single().health,
        )
    }

    @Test
    fun `a title without an IMDb id has no releases`() = runTest {
        val service = fakeSourceService { url ->
            if (url.isIndexer()) newznabResults("Movie.2020.1080p") else """{"id":1}"""
        }

        assertEquals(
            expected = Outcome.Ok(emptyList<Source>()),
            actual = service.sources(movie),
        )
    }

    @Test
    fun `a title with a blank IMDb id does not query indexers`() = runTest {
        var indexerRequests = 0
        val service = fakeSourceService { url ->
            if (url.isIndexer()) {
                indexerRequests++
                newznabResults("Movie.2020.1080p")
            } else {
                """{"id":1,"external_ids":{"imdb_id":"  "}}"""
            }
        }

        assertEquals(
            expected = Outcome.Ok(emptyList()),
            actual = service.sources(movie),
        )
        assertEquals(
            expected = 0,
            actual = indexerRequests,
        )
    }

    @Test
    fun `the original language comes from the search without asking TMDB again`() = runTest {
        var tmdbRequests = 0
        val service = fakeSourceService { url ->
            if (url.isIndexer()) {
                newznabResults("Movie.2020.1080p")
            } else {
                tmdbRequests++
                movieDetail
            }
        }

        service.sources(movie)
        service.sources(movie)

        assertEquals(
            expected = "ja",
            actual = service.originalLanguage(movie),
        )
        assertEquals(
            expected = 1,
            actual = tmdbRequests,
        )
    }

    @Test
    fun `English audio puts dual audio ahead of untagged releases of a Japanese title`() = runTest {
        val service = fakeSourceService(language = Language.ENGLISH) { url ->
            if (url.isIndexer()) newznabResults("Movie.2020.1080p.WEB", "Movie.2020.DUAL.1080p.WEB") else movieDetail
        }

        assertEquals(
            expected = listOf("Movie.2020.DUAL.1080p.WEB", "Movie.2020.1080p.WEB"),
            actual = assertIs<Outcome.Ok<List<Source>>>(service.sources(movie)).value.map { it.releaseName },
        )
    }

    @Test
    fun `a failed anime text search keeps the season search's releases`() = runTest {
        val show = """
            {"id":2,"name":"Show","original_language":"ja","genres":[{"id":16,"name":"Animation"}],
             "external_ids":{"tvdb_id":3},"seasons":[{"season_number":1,"name":"Season 1","episode_count":12}]}
        """.trimIndent()
        val service = fakeSourceService { url ->
            when {
                url.parameters["t"] == "search" -> null
                url.isIndexer() -> newznabResults("Show.S01E02.1080p.WEB")
                url.encodedPath == "/3/tv/2" -> show
                url.encodedPath == "/3/tv/2/episode_groups" -> """{"results":[]}"""
                else -> null
            }
        }

        assertEquals(
            expected = listOf("Show.S01E02.1080p.WEB"),
            actual = assertIs<Outcome.Ok<List<Source>>>(service.sources(PlayTarget.Episode(2, 1, 2)))
                .value
                .map { it.releaseName },
        )
    }

    @Test
    fun `a show with a remembered release group ranks that group first on the next episode`() = runTest {
        val show = """
            {"id":2,"name":"Show","original_language":"en","genres":[],
             "external_ids":{"tvdb_id":3},"seasons":[{"season_number":1,"name":"Season 1","episode_count":12}]}
        """.trimIndent()
        val groups = SeriesReleaseGroupStore(testDatabase())
        groups.remember(
            tmdbId = 2,
            releaseGroup = "teamalpha",
        )
        val service = fakeSourceService(seriesReleaseGroups = groups) { url ->
            when {
                url.isIndexer() -> newznabResults(
                    "Show.S01E02.1080p.WEB-TeamBeta",
                    "Show.S01E02.1080p.WEB-TeamAlpha",
                )
                url.encodedPath == "/3/tv/2" -> show
                else -> null
            }
        }

        assertEquals(
            expected = listOf("Show.S01E02.1080p.WEB-TeamAlpha", "Show.S01E02.1080p.WEB-TeamBeta"),
            actual = assertIs<Outcome.Ok<List<Source>>>(service.sources(PlayTarget.Episode(2, 1, 2)))
                .value
                .map { it.releaseName },
        )
    }

    @Test
    fun `warm populates the search cache and deduplicates concurrent searches`() = runTest {
        val indexerCalls = AtomicInteger(0)
        val service = fakeSourceService { url ->
            if (url.isIndexer()) {
                indexerCalls.incrementAndGet()
                newznabResults("Movie.2020.1080p.WEB")
            } else {
                movieDetail
            }
        }

        coroutineScope {
            listOf(
                async { service.warm(movie) },
                async { service.sources(movie) },
            ).awaitAll()
        }
        service.sources(movie)

        assertEquals(
            expected = 1,
            actual = indexerCalls.get(),
        )
    }

    @Test
    fun `a transient indexer failure on a non-anime episode is not cached as empty`() = runTest {
        val show = """
            {"id":42,"name":"Sample Show","original_language":"en","genres":[{"id":18,"name":"Drama"}],
             "external_ids":{"tvdb_id":99},"seasons":[{"season_number":1,"name":"Season 1","episode_count":2}]}
        """.trimIndent()
        var indexerDown = true
        val episode = PlayTarget.Episode(tmdbId = 42, season = 1, episode = 2)
        val service = fakeSourceService { url ->
            when {
                url.isIndexer() -> if (indexerDown) null else newznabResults("Sample.Show.S01E02.1080p.WEB-TeamAlpha")
                url.encodedPath == "/3/tv/42" -> show
                else -> null
            }
        }

        service.warm(episode)
        assertIs<Outcome.Unavailable>(service.sources(episode))

        indexerDown = false
        assertEquals(
            expected = listOf("Sample.Show.S01E02.1080p.WEB-TeamAlpha"),
            actual = assertIs<Outcome.Ok<List<Source>>>(service.sources(episode)).value.map { it.releaseName },
        )
    }

    @Test
    fun `original language survives past the search cache TTL while searches refresh`() = runTest {
        var now = Instant.EPOCH
        var indexerCalls = 0
        val service = fakeSourceService(clock = { now }) { url ->
            if (url.isIndexer()) {
                indexerCalls++
                newznabResults("Movie.2020.1080p")
            } else {
                movieDetail
            }
        }

        service.sources(movie)
        now += Duration.ofMinutes(15)

        assertEquals(
            expected = "ja",
            actual = service.originalLanguage(movie),
        )
        service.sources(movie)
        assertEquals(
            expected = 2,
            actual = indexerCalls,
        )
    }

    private fun Url.isIndexer() = encodedPath == "/api"

    @Test
    fun `a remembered dub ranks dual-audio releases first only while audio memory is on`() = runTest {
        val untagged = "Sample.Show.S01E02.1080p.WEB-GroupA"
        val dualAudio = "Sample.Show.S01E02.DUAL.1080p.WEB-GroupB"
        val show = """
            {"id":42,"name":"Sample Show","original_language":"ja","genres":[{"id":18,"name":"Drama"}],
             "external_ids":{"tvdb_id":99},"seasons":[{"season_number":1,"name":"Season 1","episode_count":2}]}
        """.trimIndent()
        val episode = PlayTarget.Episode(
            tmdbId = 42,
            season = 1,
            episode = 2,
        )
        val seriesTracks = SeriesTrackSelectionStore(testDatabase())
        var rememberAudio = true
        val service = fakeSourceService(
            seriesTracks = seriesTracks,
            rememberAudioSelections = { rememberAudio },
        ) { url ->
            when {
                url.isIndexer() -> newznabResults(untagged, dualAudio)
                url.encodedPath == "/3/tv/42" -> show
                else -> null
            }
        }
        suspend fun firstRelease() =
            assertIs<Outcome.Ok<List<Source>>>(service.sources(episode)).value.first().releaseName

        assertEquals(untagged, firstRelease())

        seriesTracks.rememberAudio(
            tmdbId = 42,
            audioLanguage = "eng",
        )
        assertEquals(dualAudio, firstRelease())

        rememberAudio = false
        assertEquals(untagged, firstRelease())

        rememberAudio = true
        seriesTracks.rememberAudio(
            tmdbId = 42,
            audioLanguage = "jpn",
        )
        assertEquals(untagged, firstRelease())
    }

    @Test
    fun `a remembered dub ranks other dubs last without dropping them even from the pinned group`() = runTest {
        val french = "Sample.Show.S01E02.FRENCH.1080p.WEB-GroupA"
        val untagged = "Sample.Show.S01E02.1080p.WEB-GroupB"
        val show = """
            {"id":42,"name":"Sample Show","original_language":"fr","genres":[{"id":18,"name":"Drama"}],
             "external_ids":{"tvdb_id":99},"seasons":[{"season_number":1,"name":"Season 1","episode_count":2}]}
        """.trimIndent()
        val seriesTracks = SeriesTrackSelectionStore(testDatabase())
        seriesTracks.rememberAudio(
            tmdbId = 42,
            audioLanguage = "eng",
        )
        val releaseGroups = SeriesReleaseGroupStore(testDatabase())
        releaseGroups.remember(
            tmdbId = 42,
            releaseGroup = "groupa",
        )
        val service = fakeSourceService(
            seriesTracks = seriesTracks,
            seriesReleaseGroups = releaseGroups,
        ) { url ->
            when {
                url.isIndexer() -> newznabResults(french, untagged)
                url.encodedPath == "/3/tv/42" -> show
                else -> null
            }
        }

        val outcome = service.sources(
            PlayTarget.Episode(
                tmdbId = 42,
                season = 1,
                episode = 2,
            ),
        )

        assertEquals(
            expected = listOf(untagged, french),
            actual = assertIs<Outcome.Ok<List<Source>>>(outcome).value.map { it.releaseName },
        )
    }
}
