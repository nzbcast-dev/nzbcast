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
import kotlin.test.assertNull

class IntroDbClientTest {
    @Test
    fun `parses episode segments and caches repeated lookups`() = runTest {
        var calls = 0
        val client = IntroDbClient(
            HttpClient(
                MockEngine { request ->
                    calls++
                    assertEquals("tt1234567", request.url.parameters["imdb_id"])
                    assertEquals("2", request.url.parameters["season"])
                    assertEquals("5", request.url.parameters["episode"])
                    respond(
                        content = """
                            {
                              "recap": {"start_sec": 0.0, "end_sec": 25.0},
                              "intro": {"start_sec": 25.0, "end_sec": 85.5},
                              "outro": {"start_sec": 1350.0, "end_sec": 1440.0}
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                },
            ),
        )
        val target = PlayTarget.Episode(
            tmdbId = 10,
            season = 2,
            episode = 5,
        )

        val first = client.segments(
            imdbId = "tt1234567",
            target = target,
        )
        val second = client.segments(
            imdbId = "tt1234567",
            target = target,
        )

        assertEquals(
            expected = listOf(
                MediaSegment(MediaSegmentKind.RECAP, 0.0, 25.0),
                MediaSegment(MediaSegmentKind.INTRO, 25.0, 85.5),
                MediaSegment(MediaSegmentKind.OUTRO, 1350.0, 1440.0),
            ),
            actual = first,
        )
        assertEquals(first, second)
        assertEquals(1, calls)
    }

    @Test
    fun `sends is_movie for movies and returns null on server failure`() = runTest {
        var sawMovieFlag = false
        val client = IntroDbClient(
            HttpClient(
                MockEngine { request ->
                    sawMovieFlag = request.url.parameters["is_movie"] == "true"
                    respondError(HttpStatusCode.ServiceUnavailable)
                },
            ),
        )

        val segments = client.segments(
            imdbId = "tt7654321",
            target = PlayTarget.Movie(tmdbId = 99),
        )

        assertNull(segments)
        assertEquals(true, sawMovieFlag)
    }

    @Test
    fun `returns empty list on not found`() = runTest {
        val client = IntroDbClient(
            HttpClient(
                MockEngine { respondError(HttpStatusCode.NotFound) },
            ),
        )

        val segments = client.segments(
            imdbId = "tt7654321",
            target = PlayTarget.Episode(
                tmdbId = 10,
                season = 1,
                episode = 1,
            ),
        )

        assertEquals(emptyList(), segments)
    }
}
