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
import nzbcast.shared.playback.PlayTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class AniSkipClientTest {
    @Test
    fun `maps TMDB show to MAL id by season and parses op and ed skip times`() = runTest {
        var armCalls = 0
        var skipCalls = 0
        val client = AniSkipClient(
            HttpClient(
                MockEngine { request ->
                    when (request.url.host) {
                        "arm.haglund.dev" -> {
                            armCalls++
                            assertEquals("500", request.url.parameters["id"])
                            respond(
                                content = """[{"myanimelist": 1001}, {"myanimelist": 2002}]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                            )
                        }
                        "api.aniskip.com" -> {
                            skipCalls++
                            assertEquals("/v2/skip-times/2002/3", request.url.encodedPath)
                            respond(
                                content = """
                                    {
                                      "found": true,
                                      "results": [
                                        {"skipType": "op", "interval": {"startTime": 30.0, "endTime": 120.0}},
                                        {"skipType": "ed", "interval": {"startTime": 1330.0, "endTime": 1420.0}}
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
            ),
        )
        val episode = PlayTarget.Episode(
            tmdbId = 500,
            season = 2,
            episode = 3,
        )

        val first = client.segments(
            episode = episode,
            durationSeconds = 1420.0,
        )
        val second = client.segments(
            episode = episode,
            durationSeconds = 1420.0,
        )

        assertEquals(
            expected = listOf(
                MediaSegment(MediaSegmentKind.INTRO, 30.0, 120.0),
                MediaSegment(MediaSegmentKind.OUTRO, 1330.0, 1420.0),
            ),
            actual = first,
        )
        assertEquals(first, second)
        assertEquals(1, armCalls)
        assertEquals(1, skipCalls)
    }

    @Test
    fun `returns empty when season exceeds mapped MAL entries`() = runTest {
        val client = AniSkipClient(
            HttpClient(
                MockEngine {
                    respond(
                        content = """[{"myanimelist": 1001}]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                },
            ),
        )

        val segments = client.segments(
            episode = PlayTarget.Episode(
                tmdbId = 500,
                season = 2,
                episode = 1,
            ),
            durationSeconds = 1420.0,
        )

        assertEquals(emptyList(), segments)
    }
}
