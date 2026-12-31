package nzbcast.server.playback

import io.github.carterhudson.usenet.NntpServer
import io.github.carterhudson.usenet.UsenetClient
import io.github.carterhudson.usenet.ktor.StreamRegistry
import io.ktor.http.Url
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.sources.Language
import nzbcast.server.sources.LanguagePreferences
import nzbcast.server.sources.fakeSourceService
import nzbcast.server.sources.newznabResults
import nzbcast.server.sources.testDatabase
import nzbcast.server.stats.StatsCollector
import nzbcast.server.stats.playbackStats
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.PlayFailure
import nzbcast.shared.playback.PlayRequest
import nzbcast.shared.playback.PlayResult
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.VideoCodec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

private const val INDEXER_ERROR = """<error code="429" description="Request limit reached"/>"""

class PlaybackServiceTest {
    private val database = testDatabase()
    private val failedReleases = FailedReleaseStore(database)

    /** Plays against TMDB and one indexer answered by [answer], and a Usenet server nothing listens on. */
    private fun playback(
        answer: (Url) -> String?,
        parallelAttempts: Int = 3,
        stats: StatsCollector? = null,
    ) = PlaybackService(
        sources = fakeSourceService(
            failedReleases = failedReleases,
            answer = answer,
        ),
        languages = {
            LanguagePreferences(
                audio = null,
                subtitles = Language.ENGLISH,
                subtitlesAlways = false,
            )
        },
        usenet = UsenetClient(
            NntpServer(
                host = "127.0.0.1",
                port = 9,
                tls = false,
                connections = 1,
            ),
        ),
        streams = StreamRegistry(),
        streamBaseUrl = "http://127.0.0.1:8700",
        usenetServers = 1,
        unavailable = UnavailableStore(database),
        parallelAttempts = parallelAttempts,
        stats = stats,
    )

    /** Releases whose NZB was asked for, in request order. */
    private val fetchedOrder: MutableList<String> = CopyOnWriteArrayList()

    /** Releases whose NZB was asked for, by name. */
    private val fetched: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** TMDB and an indexer listing [releases], whose NZB links all answer with an indexer error. */
    private fun movieAnswers(
        releases: List<String> = listOf("Movie.2020.1080p.WEB"),
    ): (Url) -> String? = { url ->
        when {
            url.encodedPath == "/3/movie/1" -> """{"id":1,"original_language":"en","external_ids":{"imdb_id":"tt1"}}"""
            url.encodedPath == "/api" -> newznabResults(*releases.toTypedArray())
            url.encodedPath.startsWith("/get/") -> {
                val id = url.encodedPath.removePrefix("/get/")
                fetched += id
                fetchedOrder += id
                INDEXER_ERROR
            }
            else -> null
        }
    }

    private val threeReleases = listOf("Movie.2020.1080p.WEB", "Movie.2020.1080p.BluRay", "Movie.2020.720p.WEB")

    @Test
    fun `a play that fails is counted once in the stats`() = runTest {
        val stats = StatsCollector()

        playback(
            answer = movieAnswers(),
            stats = stats,
        ).play(PlayRequest(target = PlayTarget.Movie(1)))

        val counted = stats.playbackStats()
        assertEquals(
            expected = 1L,
            actual = counted.failedCount,
        )
        assertEquals(
            expected = 0L,
            actual = counted.openedCount,
        )
    }

    @Test
    fun `a chosen release is the only one tried`() = runTest {
        playback(movieAnswers(releases = threeReleases)).play(
            PlayRequest(
                target = PlayTarget.Movie(1),
                sourceId = "Movie.2020.720p.WEB",
            ),
        )

        assertEquals(
            expected = setOf("Movie.2020.720p.WEB"),
            actual = fetched,
        )
    }

    @Test
    fun `releases known to be dead are not tried again`() = runTest {
        failedReleases.markFailed("Movie.2020.1080p.WEB")

        playback(movieAnswers(releases = threeReleases)).play(
            PlayRequest(
                target = PlayTarget.Movie(1),
                failedSourceId = "Movie.2020.720p.WEB",
            ),
        )

        assertEquals(
            expected = setOf("Movie.2020.1080p.BluRay"),
            actual = fetched,
        )
    }

    @Test
    fun `resume preferredSourceId is skipped when it does not fit the client codec capabilities`() = runTest {
        val av1 = "Movie.2020.1080p.WEB.AV1-GroupA"
        val h264 = "Movie.2020.1080p.WEB.x264-GroupB"

        playback(
            answer = movieAnswers(releases = listOf(av1, h264)),
            parallelAttempts = 1,
        ).play(
            PlayRequest(
                target = PlayTarget.Movie(1),
                preferredSourceId = av1,
                client = ClientCapabilities(supportedVideoCodecs = setOf(VideoCodec.H264)),
            ),
        )

        assertEquals(
            expected = listOf(h264, av1),
            actual = fetchedOrder,
        )
    }

    @Test
    fun `resume preferredSourceId is skipped when it exceeds the client bitrate ceiling for movie and episode`() =
        runTest {
            val gb = 1_000_000_000L
            val heavy = "Movie.2020.1080p.WEB.x264-GroupA"
            val light = "Movie.2020.720p.WEB.x264-GroupB"
            val sizedRss = """
                <rss version="2.0"><channel>
                  <item>
                    <title>$heavy</title>
                    <guid>$heavy</guid>
                    <link>https://indexer/get/$heavy</link>
                    <enclosure url="https://indexer/get/$heavy" length="${20 * gb}" type="application/x-nzb"/>
                  </item>
                  <item>
                    <title>$light</title>
                    <guid>$light</guid>
                    <link>https://indexer/get/$light</link>
                    <enclosure url="https://indexer/get/$light" length="${2 * gb}" type="application/x-nzb"/>
                  </item>
                </channel></rss>
            """.trimIndent()

            val answer: (Url) -> String? = { url ->
                when {
                    url.encodedPath == "/3/movie/1" ->
                        """{"id":1,"runtime":100,"original_language":"en","external_ids":{"imdb_id":"tt1"}}"""
                    url.encodedPath == "/3/tv/2" ->
                        """{"id":2,"episode_run_time":[0,45],"original_language":"en","external_ids":{"tvdb_id":99}}"""
                    url.encodedPath == "/api" -> sizedRss
                    url.encodedPath.startsWith("/get/") -> {
                        val id = url.encodedPath.removePrefix("/get/")
                        fetched += id
                        fetchedOrder += id
                        INDEXER_ERROR
                    }
                    else -> null
                }
            }

            // Movie (100 min): 20 GB = 26.7 Mbps > 10 Mbps cap, 2 GB = 2.7 Mbps fits.
            playback(
                answer = answer,
                parallelAttempts = 1,
            ).play(
                PlayRequest(
                    target = PlayTarget.Movie(1),
                    preferredSourceId = heavy,
                    client = ClientCapabilities(maxBitrateBps = 10_000_000L),
                ),
            )
            assertEquals(
                expected = listOf(light, heavy),
                actual = fetchedOrder,
            )

            // Episode (episode_run_time [0, 45] -> 45 min): 20 GB = 59 Mbps > 10 Mbps cap, 2 GB = 5.9 Mbps fits.
            fetchedOrder.clear()
            playback(
                answer = answer,
                parallelAttempts = 1,
            ).play(
                PlayRequest(
                    target = PlayTarget.Episode(
                        tmdbId = 2,
                        season = 1,
                        episode = 1,
                    ),
                    preferredSourceId = heavy,
                    client = ClientCapabilities(maxBitrateBps = 10_000_000L),
                ),
            )
            assertEquals(
                expected = listOf(light, heavy),
                actual = fetchedOrder,
            )
        }

    @Test
    fun `an indexer error in place of an NZB leaves the release eligible`() = runTest {
        val result = playback(movieAnswers()).play(PlayRequest(PlayTarget.Movie(1)))

        assertEquals(
            expected = PlayResult.Failed(PlayFailure.Unreachable("Indexer")),
            actual = result,
        )
        assertEquals(
            expected = emptySet(),
            actual = failedReleases.all(),
        )
    }

    @Test
    fun `a check says nothing plays only when no release is left`() = runTest {
        assertEquals(
            expected = Playability.NOTHING_PLAYS,
            actual = playback(movieAnswers(releases = emptyList())).check(PlayTarget.Movie(1)),
        )

        threeReleases.forEach { failedReleases.markFailed(it) }
        assertEquals(
            expected = Playability.NOTHING_PLAYS,
            actual = playback(movieAnswers(releases = threeReleases)).check(PlayTarget.Movie(1)),
        )
        assertEquals(emptySet(), fetched)
    }

    @Test
    // Not runTest, whose skipped time would run out the check's timeout at once.
    fun `a check tries three releases, and an indexer error leaves it unknown`() = runBlocking {
        val releases = threeReleases + "Movie.2020.480p.WEB"

        assertEquals(
            expected = Playability.UNKNOWN,
            actual = playback(movieAnswers(releases = releases)).check(PlayTarget.Movie(1)),
        )
        assertEquals(3, fetched.size, "Fetched $fetched")
        assertEquals(
            expected = Playability.UNKNOWN,
            actual = playback(answer = { null }).check(PlayTarget.Movie(1)),
        )
    }
}
