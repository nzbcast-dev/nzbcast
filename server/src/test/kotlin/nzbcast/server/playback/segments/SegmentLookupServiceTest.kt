package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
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
            introDb = IntroDbClient(http),
            aniSkip = AniSkipClient(http),
        )

        val segments = service.segments(
            target = PlayTarget.Episode(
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
            introDb = IntroDbClient(http),
            aniSkip = AniSkipClient(http),
        )

        val segments = service.segments(
            target = PlayTarget.Episode(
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
            target = PlayTarget.Episode(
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
            target = PlayTarget.Movie(tmdbId = 999),
            durationSeconds = 5400.0,
        )
        assertEquals(emptyList(), failedSegments)
    }
}
