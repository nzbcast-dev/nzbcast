package nzbcast.server.catalog.tmdb

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class TmdbClientTest {
    @Test
    fun `httpClient enforces configured request timeout`() = runTest {
        val engine = MockEngine.create {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler {
                delay(5.seconds)
                respond(
                    content = """{"genres":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = ContentType.Application.Json.toString(),
                    ),
                )
            }
        }

        TmdbClient(
            http = TmdbClient.httpClient(
                readToken = "token",
                engine = engine,
                requestTimeout = 50.milliseconds,
            ),
        ).use { client ->
            assertFailsWith<HttpRequestTimeoutException> {
                client.movieGenres()
            }
        }
    }
}
