package nzbcast.server.catalog.omdb

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import nzbcast.server.library.LibraryDatabase
import nzbcast.server.library.OmdbRatingsStore
import nzbcast.server.library.OmdbRatingsTable
import nzbcast.shared.catalog.Ratings
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days

class OmdbClientTest {
    private val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
    private var now = 1_000_000_000_000L
    private val store = OmdbRatingsStore(
        database = database,
        clock = { now },
    )

    @Test
    fun `serves from memory cache on repeat calls and sqlite store across restarts`() = runTest {
        var httpCalls = 0
        val http = mockClient {
            httpCalls++
            respondJson(
                """{"Response":"True","imdbRating":"8.3","Ratings":[{"Source":"Rotten Tomatoes","Value":"94%"}]}""",
            )
        }
        val firstClient = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        val expected = Ratings(
            rottenTomatoesPercent = 94,
            imdbRating = 8.3,
        )
        assertEquals(
            expected = expected,
            actual = firstClient.ratings("tt0000001"),
        )
        assertEquals(
            expected = expected,
            actual = firstClient.ratings("tt0000001"),
        )
        assertEquals(
            expected = 1,
            actual = httpCalls,
        )

        val restartedClient = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )
        assertEquals(
            expected = expected,
            actual = restartedClient.ratings("tt0000001"),
        )
        assertEquals(
            expected = 1,
            actual = httpCalls,
        )
    }

    @Test
    fun `refetches from http after sqlite ttl expires and updates store`() = runTest {
        var httpCalls = 0
        val http = mockClient {
            httpCalls++
            val rating = if (httpCalls == 1) "7.5" else "8.1"
            respondJson("""{"Response":"True","imdbRating":"$rating","Ratings":[]}""")
        }
        val client = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 7.5,
            ),
            actual = client.ratings("tt0000002"),
        )

        // Past memory cache TTL (1d) but within SQLite rated TTL (30d): SQLite serves without HTTP.
        now += 2.days.inWholeMilliseconds
        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 7.5,
            ),
            actual = client.ratings("tt0000002"),
        )
        assertEquals(
            expected = 1,
            actual = httpCalls,
        )

        // Past SQLite rated TTL (30d): refetches from HTTP and refreshes store.
        now += 29.days.inWholeMilliseconds
        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 8.1,
            ),
            actual = client.ratings("tt0000002"),
        )
        assertEquals(
            expected = 2,
            actual = httpCalls,
        )
    }

    @Test
    fun `caches valid unrated response for unrated ttl then refetches`() = runTest {
        var httpCalls = 0
        val http = mockClient {
            httpCalls++
            if (httpCalls == 1) {
                respondJson("""{"Response":"True","imdbRating":"N/A","Ratings":[]}""")
            } else {
                respondJson("""{"Response":"True","imdbRating":"7.9","Ratings":[]}""")
            }
        }
        val client = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        assertEquals(
            expected = NO_RATINGS,
            actual = client.ratings("tt0000003"),
        )

        now += 3.days.inWholeMilliseconds
        assertEquals(
            expected = NO_RATINGS,
            actual = client.ratings("tt0000003"),
        )
        assertEquals(
            expected = 1,
            actual = httpCalls,
        )

        now += 5.days.inWholeMilliseconds
        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 7.9,
            ),
            actual = client.ratings("tt0000003"),
        )
        assertEquals(
            expected = 2,
            actual = httpCalls,
        )
    }

    @Test
    fun `does not cache Response False in memory or sqlite`() = runTest {
        var httpCalls = 0
        val http = mockClient {
            httpCalls++
            if (httpCalls == 1) {
                respondJson("""{"Response":"False","Error":"Request limit reached!"}""")
            } else {
                respondJson("""{"Response":"True","imdbRating":"8.0","Ratings":[]}""")
            }
        }
        val client = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        assertEquals(
            expected = NO_RATINGS,
            actual = client.ratings("tt0000004"),
        )
        assertNull(store.find("tt0000004"))

        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 8.0,
            ),
            actual = client.ratings("tt0000004"),
        )
        assertEquals(
            expected = 2,
            actual = httpCalls,
        )
    }

    @Test
    fun `does not cache non-2xx responses or network errors`() = runTest {
        var httpCalls = 0
        val http = mockClient {
            httpCalls++
            when (httpCalls) {
                1 -> respond(
                    content = "Service Unavailable",
                    status = HttpStatusCode.ServiceUnavailable,
                )
                2 -> throw IllegalStateException("network down")
                else -> respondJson("""{"Response":"True","imdbRating":"7.2","Ratings":[]}""")
            }
        }
        val client = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        assertEquals(
            expected = NO_RATINGS,
            actual = client.ratings("tt0000005"),
        )
        assertNull(store.find("tt0000005"))

        assertEquals(
            expected = NO_RATINGS,
            actual = client.ratings("tt0000005"),
        )
        assertNull(store.find("tt0000005"))

        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 7.2,
            ),
            actual = client.ratings("tt0000005"),
        )
        assertEquals(
            expected = 3,
            actual = httpCalls,
        )
    }

    @Test
    fun `returns fetched scores when sqlite store fails`() = runTest {
        transaction(database) {
            SchemaUtils.drop(OmdbRatingsTable)
        }
        val http = mockClient {
            respondJson("""{"Response":"True","imdbRating":"8.5","Ratings":[]}""")
        }
        val client = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        assertEquals(
            expected = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = 8.5,
            ),
            actual = client.ratings("tt0000007"),
        )
    }

    @Test
    fun `rethrows CancellationException`() = runTest {
        val http = mockClient {
            throw CancellationException("cancelled")
        }
        val client = OmdbClient(
            apiKey = "test-key",
            http = http,
            store = store,
            clock = { now },
        )

        assertFailsWith<CancellationException> {
            client.ratings("tt0000006")
        }
    }

    private fun mockClient(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient = HttpClient(MockEngine(handler))

    private fun MockRequestHandleScope.respondJson(
        body: String,
    ) = respond(
        content = body,
        status = HttpStatusCode.OK,
        headers = headersOf(
            name = HttpHeaders.ContentType,
            value = ContentType.Application.Json.toString(),
        ),
    )
}
