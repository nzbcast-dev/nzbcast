package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.shared.playback.PlayTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class SegmentLookupServiceTest {
    private val mappedAnimeJson = """
        [
          {
            "mal_id": 5005,
            "type": "TV",
            "themoviedb_id": {"tv": 555},
            "season": {"tvdb": 4, "tmdb": 1},
            "episode_offset": {"tmdb": 50}
          }
        ]
    """.trimIndent()

    private val mappedEpisode = PlayTarget.Episode(
        tmdbId = 555,
        season = 1,
        episode = 52,
    )

    private fun MockRequestHandleScope.respondJson(content: String) = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )
    @Test
    fun `fills missing anime outro from AniSkip while keeping IntroDB intro`() = runTest {
        val http = HttpClient(
            MockEngine { request ->
                when (request.url.host) {
                    "api.introdb.app" -> respond(
                        content = """{"intro": {"start_sec": 10.0, "end_sec": 100.0}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    "raw.githubusercontent.com" -> respond(
                        content = """
                            [{"mal_id": 4004, "type": "TV", "themoviedb_id": {"tv": 77}, "season": {"tmdb": 1}}]
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    "api.aniskip.com" -> respond(
                        content = """
                            {
                              "found": true,
                              "results": [
                                {"skipType": "op", "interval": {"startTime": 12.0, "endTime": 102.0}},
                                {"skipType": "ed", "interval": {"startTime": 1320.0, "endTime": 1410.0}}
                              ]
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    else -> respondError(HttpStatusCode.NotFound)
                }
            },
        )
        val service = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = true,
                    imdbId = "tt9999999",
                )
            },
            http = http,
        )

        val segments = service.segments(
            episode = PlayTarget.Episode(
                tmdbId = 77,
                season = 1,
                episode = 4,
            ),
            durationSeconds = 1420.0,
        )

        assertEquals(
            expected = listOf(
                MediaSegment(MediaSegmentKind.INTRO, 10.0, 100.0),
                MediaSegment(MediaSegmentKind.OUTRO, 1320.0, 1410.0),
            ),
            actual = segments,
        )
    }

    @Test
    fun `skips AniSkip for non-anime shows`() = runTest {
        var aniSkipCalled = false
        val http = HttpClient(
            MockEngine { request ->
                when (request.url.host) {
                    "api.introdb.app" -> respondError(HttpStatusCode.NotFound)
                    else -> {
                        aniSkipCalled = true
                        respondError(HttpStatusCode.NotFound)
                    }
                }
            },
        )
        val service = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = false,
                    imdbId = "tt1111111",
                )
            },
            http = http,
        )

        val segments = service.segments(
            episode = PlayTarget.Episode(
                tmdbId = 88,
                season = 1,
                episode = 1,
            ),
            durationSeconds = 2700.0,
        )

        assertEquals(emptyList(), segments)
        assertEquals(false, aniSkipCalled)
    }

    @Test
    fun `queries TmdbClient directly and returns empty when TMDB fails`() = runTest {
        val tmdb = TmdbClient(
            TmdbClient.httpClient(
                readToken = "token",
                engine = MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/3/tv/77" -> respond(
                            content = """
                                {
                                  "id": 77,
                                  "name": "Sample Show",
                                  "original_language": "ja",
                                  "genres": [{"id": 16, "name": "Animation"}],
                                  "external_ids": {"imdb_id": "tt9999999"}
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                        else -> respondError(HttpStatusCode.ServiceUnavailable)
                    }
                },
            ),
        )
        val http = HttpClient(
            MockEngine { request ->
                when (request.url.host) {
                    "api.introdb.app" -> respond(
                        content = """{"intro": {"start_sec": 5.0, "end_sec": 95.0}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    else -> respondError(HttpStatusCode.NotFound)
                }
            },
        )
        val service = SegmentLookupService(
            tmdb = tmdb,
            http = http,
        )

        val okSegments = service.segments(
            episode = PlayTarget.Episode(
                tmdbId = 77,
                season = 1,
                episode = 1,
            ),
            durationSeconds = 1420.0,
        )
        assertEquals(
            expected = listOf(MediaSegment(MediaSegmentKind.INTRO, 5.0, 95.0)),
            actual = okSegments,
        )

        val failedSegments = service.segments(
            episode = PlayTarget.Episode(
                tmdbId = 999,
                season = 1,
                episode = 1,
            ),
            durationSeconds = 2700.0,
        )
        assertEquals(emptyList(), failedSegments)
    }

    @Test
    fun `retries IntroDB with TVDB season numbering for anime and fills remaining kinds from AniSkip`() = runTest {
        val introDbQueries = mutableListOf<Pair<String, String>>()
        var animeListFetches = 0
        val http = HttpClient(
            MockEngine { request ->
                when (request.url.host) {
                    "api.introdb.app" -> {
                        val season = request.url.parameters["season"].orEmpty()
                        val episode = request.url.parameters["episode"].orEmpty()
                        introDbQueries += season to episode
                        if (season == "4" && episode == "2") {
                            respond(
                                content = """{"intro": {"start_sec": 70.0, "end_sec": 160.0}}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                            )
                        } else {
                            respond(
                                content = """{"intro": null, "recap": null, "outro": null}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                            )
                        }
                    }
                    "raw.githubusercontent.com" -> {
                        animeListFetches++
                        respond(
                            content = """
                                [
                                  {
                                    "mal_id": 5005,
                                    "type": "TV",
                                    "themoviedb_id": {"tv": 555},
                                    "season": {"tvdb": 4, "tmdb": 1},
                                    "episode_offset": {"tmdb": 50}
                                  }
                                ]
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                    "api.aniskip.com" -> {
                        assertEquals("/v2/skip-times/5005/2", request.url.encodedPath)
                        respond(
                            content = """
                                {
                                  "found": true,
                                  "results": [
                                    {"skipType": "op", "interval": {"startTime": 72.0, "endTime": 162.0}},
                                    {"skipType": "ed", "interval": {"startTime": 1310.0, "endTime": 1400.0}}
                                  ]
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                    else -> respondError(HttpStatusCode.NotFound)
                }
            },
        )
        val tmdb = TmdbClient(
            TmdbClient.httpClient(
                readToken = "token",
                engine = MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/3/tv/555" -> respond(
                            content = """
                                {
                                  "id": 555,
                                  "name": "Sample Show",
                                  "original_language": "ja",
                                  "genres": [{"id": 16, "name": "Animation"}],
                                  "external_ids": {"imdb_id": "tt5555555"}
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                        else -> respondError(HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        val service = SegmentLookupService(
            tmdb = tmdb,
            http = http,
        )

        val segments = service.segments(
            episode = PlayTarget.Episode(
                tmdbId = 555,
                season = 1,
                episode = 52,
            ),
            durationSeconds = 1420.0,
        )

        assertEquals(
            expected = listOf("1" to "52", "4" to "2"),
            actual = introDbQueries,
        )
        assertEquals(1, animeListFetches)
        assertEquals(
            expected = listOf(
                MediaSegment(MediaSegmentKind.INTRO, 70.0, 160.0),
                MediaSegment(MediaSegmentKind.OUTRO, 1310.0, 1400.0),
            ),
            actual = segments,
        )
    }

    @Test
    fun `skips the TVDB retry when IntroDB has segments`() = runTest {
        var introDbQueries = 0
        val service = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = true,
                    imdbId = "tt5555555",
                )
            },
            http = HttpClient(
                MockEngine { request ->
                    when (request.url.host) {
                        "api.introdb.app" -> {
                            introDbQueries++
                            respondJson(
                                """
                                    {
                                      "intro": {"start_sec": 10.0, "end_sec": 100.0},
                                      "outro": {"start_sec": 1300.0, "end_sec": 1390.0}
                                    }
                                """.trimIndent(),
                            )
                        }
                        else -> respondError(HttpStatusCode.NotFound)
                    }
                },
            ),
        )

        val segments = service.segments(
            episode = mappedEpisode,
            durationSeconds = 1420.0,
        )

        assertEquals(1, introDbQueries)
        assertEquals(
            expected = listOf(
                MediaSegment(MediaSegmentKind.INTRO, 10.0, 100.0),
                MediaSegment(MediaSegmentKind.OUTRO, 1300.0, 1390.0),
            ),
            actual = segments,
        )
    }

    @Test
    fun `skips the TVDB retry when IntroDB fails`() = runTest {
        var introDbQueries = 0
        val service = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = true,
                    imdbId = "tt5555555",
                )
            },
            http = HttpClient(
                MockEngine { request ->
                    when (request.url.host) {
                        "api.introdb.app" -> {
                            introDbQueries++
                            respondError(HttpStatusCode.ServiceUnavailable)
                        }
                        "raw.githubusercontent.com" -> respondJson(mappedAnimeJson)
                        "api.aniskip.com" -> respondJson(
                            """
                                {
                                  "found": true,
                                  "results": [
                                    {"skipType": "op", "interval": {"startTime": 72.0, "endTime": 162.0}}
                                  ]
                                }
                            """.trimIndent(),
                        )
                        else -> respondError(HttpStatusCode.NotFound)
                    }
                },
            ),
        )

        val segments = service.segments(
            episode = mappedEpisode,
            durationSeconds = 1420.0,
        )

        assertEquals(1, introDbQueries)
        assertEquals(
            expected = listOf(MediaSegment(MediaSegmentKind.INTRO, 72.0, 162.0)),
            actual = segments,
        )
    }

    @Test
    fun `falls back to AniSkip when both IntroDB lookups miss`() = runTest {
        var introDbQueries = 0
        val service = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = true,
                    imdbId = "tt5555555",
                )
            },
            http = HttpClient(
                MockEngine { request ->
                    when (request.url.host) {
                        "api.introdb.app" -> {
                            introDbQueries++
                            respondError(HttpStatusCode.NotFound)
                        }
                        "raw.githubusercontent.com" -> respondJson(mappedAnimeJson)
                        "api.aniskip.com" -> respondJson(
                            """
                                {
                                  "found": true,
                                  "results": [
                                    {"skipType": "op", "interval": {"startTime": 72.0, "endTime": 162.0}},
                                    {"skipType": "ed", "interval": {"startTime": 1310.0, "endTime": 1400.0}}
                                  ]
                                }
                            """.trimIndent(),
                        )
                        else -> respondError(HttpStatusCode.NotFound)
                    }
                },
            ),
        )

        val segments = service.segments(
            episode = mappedEpisode,
            durationSeconds = 1420.0,
        )

        assertEquals(2, introDbQueries)
        assertEquals(
            expected = listOf(
                MediaSegment(MediaSegmentKind.INTRO, 72.0, 162.0),
                MediaSegment(MediaSegmentKind.OUTRO, 1310.0, 1400.0),
            ),
            actual = segments,
        )
    }
}
