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
import nzbcast.api.Outcome
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.Ratings
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleSummary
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
                    "arm.haglund.dev" -> respond(
                        content = """[{"myanimelist": 4004}]""",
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
            detail = { _, _ ->
                Outcome.Ok(
                    sampleDetail(
                        imdbId = "tt9999999",
                        anime = true,
                    ),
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
            detail = { _, _ ->
                Outcome.Ok(
                    sampleDetail(
                        imdbId = "tt1111111",
                        anime = false,
                    ),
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

    private fun sampleDetail(
        imdbId: String?,
        anime: Boolean,
    ): TitleDetail = TitleDetail(
        summary = TitleSummary(
            tmdbId = 77,
            type = MediaType.SHOW,
            name = "Sample Show",
            year = 2024,
            posterUrl = null,
        ),
        overview = "",
        runtimeMinutes = 24,
        genres = emptyList(),
        anime = anime,
        backdropUrl = null,
        imdbId = imdbId,
        ratings = Ratings(
            rottenTomatoesPercent = null,
            imdbRating = null,
        ),
        similar = emptyList(),
        seasons = emptyList(),
    )
}
