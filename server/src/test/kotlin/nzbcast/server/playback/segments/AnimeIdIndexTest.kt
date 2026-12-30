package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import nzbcast.shared.playback.PlayTarget
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class AnimeIdIndexTest {
    private val sampleJson = """
        [
          {"mal_id": "not-an-int"},
          {"mal_id": 101, "type": "TV", "themoviedb_id": {"tv": 1000}, "season": {"tvdb": 1, "tmdb": 1}},
          {
            "mal_id": 102,
            "type": "TV",
            "themoviedb_id": {"tv": 1000},
            "season": {"tvdb": 2, "tmdb": 1},
            "episode_offset": {"tmdb": 24}
          },
          {
            "mal_id": 103,
            "type": "TV",
            "themoviedb_id": {"tv": 1000},
            "season": {"tvdb": 3, "tmdb": 1},
            "episode_offset": {"tmdb": 36}
          },
          {"mal_id": 201, "type": "OVA", "themoviedb_id": {"tv": 2000}, "season": {"tvdb": 0, "tmdb": 0}},
          {"mal_id": 202, "type": "TV", "themoviedb_id": {"tv": 2000}, "season": {"tvdb": 3, "tmdb": 3}},
          {
            "mal_id": 203,
            "type": "TV",
            "themoviedb_id": {"tv": 2000},
            "season": {"tvdb": 3, "tmdb": 3},
            "episode_offset": {"tvdb": 12, "tmdb": 12}
          },
          {"mal_id": 301, "type": "TV", "themoviedb_id": {"tv": 3000}},
          {"mal_id": 302, "type": "TV", "themoviedb_id": {"tv": 3000}},
          {
            "mal_id": 401,
            "type": "TV",
            "themoviedb_id": {"tv": 4000},
            "season": {"tvdb": 2, "tmdb": 1},
            "episode_offset": {"tvdb": 12, "tmdb": 24}
          }
        ]
    """.trimIndent()

    private val unmappableEntriesJson = """
        [
          {"mal_id": 501, "type": "TV", "themoviedb_id": {"tv": 5000}, "season": {"tvdb": 1, "tmdb": 1}},
          {
            "mal_id": 502,
            "type": "TV",
            "themoviedb_id": {"tv": 5000},
            "season": {"tvdb": 1, "tmdb": 1},
            "episode_offset": {"tvdb": 12}
          },
          {
            "mal_id": 512,
            "type": "TV",
            "themoviedb_id": {"tv": 5100},
            "season": {"tvdb": 1, "tmdb": 1},
            "episode_offset": {"tvdb": 12}
          },
          {"mal_id": 511, "type": "TV", "themoviedb_id": {"tv": 5100}, "season": {"tvdb": 1, "tmdb": 1}},
          {
            "mal_id": 601,
            "type": "TV",
            "themoviedb_id": {"tv": 6000},
            "season": {"tvdb": 1, "tmdb": 1},
            "episode_offset": {"tmdb": 12}
          },
          {"mal_id": 701, "type": "TV", "themoviedb_id": {"tv": 7000}, "season": {"tvdb": 0, "tmdb": 1}},
          {"mal_id": 702, "type": "TV", "themoviedb_id": {"tv": 7100}, "season": {"tmdb": 1}},
          {
            "mal_id": 703,
            "type": "TV",
            "themoviedb_id": {"tv": 7200},
            "season": {"tvdb": 2, "tmdb": 1},
            "episode_offset": {"tvdb": -5}
          }
        ]
    """.trimIndent()

    private fun indexFrom(json: String) = AnimeIdIndex(
        http = HttpClient(
            MockEngine {
                respond(
                    content = json,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        ),
    )

    private fun episode(
        tmdbId: Int,
        season: Int,
        episode: Int,
    ) = PlayTarget.Episode(
        tmdbId = tmdbId,
        season = season,
        episode = episode,
    )

    @Test
    fun `maps flat TMDB offsets and split-cour offsets to TVDB episode numbers`() = runTest {
        val index = indexFrom(sampleJson)

        // Flat TMDB S01E47 -> TVDB S03E11 (tmdb offset 36, tvdb offset 0).
        assertEquals(
            expected = episode(
                tmdbId = 1000,
                season = 3,
                episode = 11,
            ),
            actual = index.resolveTvdbEpisode(
                episode(
                    tmdbId = 1000,
                    season = 1,
                    episode = 47,
                ),
            ),
        )

        // Offset boundary: offset 24 keeps episode 24 in the first entry and maps 25 to S02E01.
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 1000,
                    season = 1,
                    episode = 24,
                ),
            ),
        )
        assertEquals(
            expected = episode(
                tmdbId = 1000,
                season = 2,
                episode = 1,
            ),
            actual = index.resolveTvdbEpisode(
                episode(
                    tmdbId = 1000,
                    season = 1,
                    episode = 25,
                ),
            ),
        )

        // Both TMDB and TVDB offsets apply: S01E26 -> local ep 2 -> TVDB S02E14.
        assertEquals(
            expected = episode(
                tmdbId = 4000,
                season = 2,
                episode = 14,
            ),
            actual = index.resolveTvdbEpisode(
                episode(
                    tmdbId = 4000,
                    season = 1,
                    episode = 26,
                ),
            ),
        )
    }

    @Test
    fun `returns null when TVDB numbering matches TMDB or season metadata is absent`() = runTest {
        val index = indexFrom(sampleJson)

        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 1000,
                    season = 1,
                    episode = 5,
                ),
            ),
        )
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 2000,
                    season = 3,
                    episode = 15,
                ),
            ),
        )
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 3000,
                    season = 2,
                    episode = 4,
                ),
            ),
        )
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 1000,
                    season = 3,
                    episode = 11,
                ),
            ),
        )
    }

    @Test
    fun `rejects ambiguous ties in either order`() = runTest {
        val index = indexFrom(unmappableEntriesJson)

        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 5000,
                    season = 1,
                    episode = 3,
                ),
            ),
        )
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 5100,
                    season = 1,
                    episode = 3,
                ),
            ),
        )
    }

    @Test
    fun `rejects same-season entries with a TMDB offset and no TVDB offset`() = runTest {
        val index = indexFrom(unmappableEntriesJson)

        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 6000,
                    season = 1,
                    episode = 15,
                ),
            ),
        )
    }

    @Test
    fun `rejects invalid TVDB season and episode targets`() = runTest {
        val index = indexFrom(unmappableEntriesJson)

        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 7000,
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 7100,
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        assertNull(
            index.resolveTvdbEpisode(
                episode(
                    tmdbId = 7200,
                    season = 1,
                    episode = 3,
                ),
            ),
        )
    }

    @Test
    fun `resolves TVDB season fallback, flat TMDB offsets, split-cour offsets, and rejects unmapped seasons`() =
        runTest {
            val index = AnimeIdIndex(
                http = HttpClient(
                    MockEngine {
                        respond(
                            content = sampleJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    },
                ),
            )

            assertEquals(
                expected = MyAnimeListEpisode(
                    myAnimeListId = 103,
                    episodeNumber = 11,
                ),
                actual = index.resolve(
                    PlayTarget.Episode(
                        tmdbId = 1000,
                        season = 3,
                        episode = 11,
                    ),
                ),
            )
            assertEquals(
                expected = MyAnimeListEpisode(
                    myAnimeListId = 103,
                    episodeNumber = 11,
                ),
                actual = index.resolve(
                    PlayTarget.Episode(
                        tmdbId = 1000,
                        season = 1,
                        episode = 47,
                    ),
                ),
            )
            assertEquals(
                expected = MyAnimeListEpisode(
                    myAnimeListId = 203,
                    episodeNumber = 3,
                ),
                actual = index.resolve(
                    PlayTarget.Episode(
                        tmdbId = 2000,
                        season = 3,
                        episode = 15,
                    ),
                ),
            )
            assertNull(
                index.resolve(
                    PlayTarget.Episode(
                        tmdbId = 2000,
                        season = 1,
                        episode = 1,
                    ),
                ),
            )
            assertEquals(
                expected = MyAnimeListEpisode(
                    myAnimeListId = 302,
                    episodeNumber = 4,
                ),
                actual = index.resolve(
                    PlayTarget.Episode(
                        tmdbId = 3000,
                        season = 2,
                        episode = 4,
                    ),
                ),
            )
        }

    @Test
    fun `caches on disk, ignores corrupt cache and empty remote, and backs off failed refreshes`() = runTest {
        val cacheFile = createTempDirectory().resolve(AnimeIdIndex.ANIME_LIST_CACHE_FILE_NAME)
        withContext(Dispatchers.IO) { cacheFile.writeText("not json") }
        var currentTime = 1_000_000L
        var remoteCalls = 0
        var remoteResponse: String? = sampleJson
        val http = HttpClient(
            MockEngine {
                remoteCalls++
                val body = remoteResponse ?: return@MockEngine respondError(HttpStatusCode.ServiceUnavailable)
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val episode = PlayTarget.Episode(
            tmdbId = 1000,
            season = 3,
            episode = 11,
        )
        val expected = MyAnimeListEpisode(
            myAnimeListId = 103,
            episodeNumber = 11,
        )

        // Corrupt disk cache triggers remote fetch and replaces the file.
        val firstRun = AnimeIdIndex(
            http = http,
            cacheFile = cacheFile,
            ttl = 24.hours,
            retryBackoff = 5.minutes,
            now = { currentTime },
        )
        assertEquals(expected, firstRun.resolve(episode))
        assertEquals(1, remoteCalls)
        withContext(Dispatchers.IO) {
            Files.setLastModifiedTime(cacheFile, FileTime.fromMillis(currentTime))
        }

        // Fresh disk cache survives a restart without calling the network.
        currentTime += 1.hours.inWholeMilliseconds
        val secondRun = AnimeIdIndex(
            http = http,
            cacheFile = cacheFile,
            ttl = 24.hours,
            retryBackoff = 5.minutes,
            now = { currentTime },
        )
        assertEquals(expected, secondRun.resolve(episode))
        assertEquals(1, remoteCalls)

        // Past TTL with empty remote response: keeps stale cache and respects retry backoff.
        remoteResponse = "[]"
        currentTime += 25.hours.inWholeMilliseconds
        val emptyRemoteRun = AnimeIdIndex(
            http = http,
            cacheFile = cacheFile,
            ttl = 24.hours,
            retryBackoff = 5.minutes,
            now = { currentTime },
        )
        assertEquals(expected, emptyRemoteRun.resolve(episode))
        assertEquals(2, remoteCalls)
        assertEquals(expected, emptyRemoteRun.resolve(episode))
        assertEquals(2, remoteCalls)

        // Past backoff while offline: tries network once and falls back to stale cache.
        remoteResponse = null
        currentTime += 6.minutes.inWholeMilliseconds
        assertEquals(expected, emptyRemoteRun.resolve(episode))
        assertEquals(3, remoteCalls)
    }

    @Test
    fun `background refresh serves stale entries without blocking concurrent lookups`() = runTest {
        val refreshStarted = CompletableDeferred<Unit>()
        val refreshGate = CompletableDeferred<Unit>()
        var currentTime = 1_000_000L
        var calls = 0
        val http = HttpClient(
            MockEngine {
                calls++
                if (calls == 2) {
                    refreshStarted.complete(Unit)
                    refreshGate.await()
                }
                val body = if (calls == 1) {
                    sampleJson
                } else {
                    """[{"mal_id": 999, "type": "TV", "themoviedb_id": {"tv": 1000}, "season": {"tvdb": 3}}]"""
                }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val index = AnimeIdIndex(
            http = http,
            ttl = 24.hours,
            refreshScope = backgroundScope,
            now = { currentTime },
        )
        val episode = PlayTarget.Episode(
            tmdbId = 1000,
            season = 3,
            episode = 11,
        )
        val stale = MyAnimeListEpisode(
            myAnimeListId = 103,
            episodeNumber = 11,
        )

        assertEquals(stale, index.resolve(episode))
        assertEquals(1, calls)

        // Past TTL: wait for refresh to start, then confirm resolve() still returns stale immediately.
        currentTime += 25.hours.inWholeMilliseconds
        assertEquals(stale, index.resolve(episode))
        refreshStarted.await()
        assertEquals(stale, index.resolve(episode))

        refreshGate.complete(Unit)
        backgroundScope.coroutineContext.job.children.forEach { it.join() }
        assertEquals(2, calls)
        assertEquals(
            expected = MyAnimeListEpisode(
                myAnimeListId = 999,
                episodeNumber = 11,
            ),
            actual = index.resolve(episode),
        )
    }
}
