package nzbcast.server.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import nzbcast.server.sources.IndexerStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds

class IndexerStatusCacheTest {
    @Test
    fun `caches working statuses longer than failed statuses`() = runTest {
        var now = 1_000_000L
        var shouldFail = true
        var calls = 0
        HttpClient(
            MockEngine {
                calls++
                val body = if (shouldFail) {
                    "<error code=\"100\" description=\"Invalid API key\"/>"
                } else {
                    "<caps><server title=\"Sample Indexer\"/></caps>"
                }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = ContentType.Application.Xml.toString(),
                    ),
                )
            },
        ).use { http ->
            val cache = IndexerStatusCache(
                http = lazyOf(http),
                clock = { now },
            )

            withContext(Dispatchers.Default) {
                val initial = cache.status(
                    url = "https://indexer.example/api",
                    apiKey = "secret",
                    timeout = 5.seconds,
                )
                assertIs<IndexerStatus.Failed>(initial)
                val callsAfterFailure = calls

                // Failed check stays cached briefly, then retries after 15 seconds.
                now += 10_000L
                assertIs<IndexerStatus.Failed>(
                    cache.status(
                        url = "https://indexer.example/api",
                        apiKey = "secret",
                        timeout = 5.seconds,
                    ),
                )
                assertEquals(callsAfterFailure, calls)

                shouldFail = false
                now += 6_000L
                val recovered = cache.status(
                    url = "https://indexer.example/api",
                    apiKey = "secret",
                    timeout = 5.seconds,
                )
                assertEquals(IndexerStatus.Working("Sample Indexer"), recovered)
                val callsAfterRecovery = calls

                // Working check stays cached for 3 minutes.
                now += 120_000L
                assertEquals(
                    expected = IndexerStatus.Working("Sample Indexer"),
                    actual = cache.status(
                        url = "https://indexer.example/api",
                        apiKey = "secret",
                        timeout = 5.seconds,
                    ),
                )
                assertEquals(callsAfterRecovery, calls)

                now += 61_000L
                cache.status(
                    url = "https://indexer.example/api",
                    apiKey = "secret",
                    timeout = 5.seconds,
                )
                assertEquals(callsAfterRecovery + 2, calls)
            }
        }
    }
}
