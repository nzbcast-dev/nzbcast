package nzbcast.jellyfin.browse.images

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds

private const val SAMPLE_IMAGE_URL = "https://image.tmdb.org/t/p/w500/sample.jpg"

class HttpImageFetcherTest {
    @Test
    fun `returns image bytes and content type on OK GET`() = runTest {
        val payload = byteArrayOf(1, 2, 3, 4)
        var seenMethod: HttpMethod? = null
        val client = mockClient { request ->
            seenMethod = request.method
            respond(
                content = payload,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    name = HttpHeaders.ContentType,
                    value = ContentType.Image.PNG.toString(),
                ),
            )
        }

        val result = HttpImageFetcher(client).fetch(
            url = SAMPLE_IMAGE_URL,
            headOnly = false,
        )

        assertEquals(HttpMethod.Get, seenMethod)
        val found = assertIs<ImageFetchResult.Found>(result)
        assertContentEquals(payload, found.bytes)
        assertEquals(ContentType.Image.PNG, found.contentType)
    }

    @Test
    fun `returns empty bytes and content type on OK HEAD`() = runTest {
        var seenMethod: HttpMethod? = null
        val client = mockClient { request ->
            seenMethod = request.method
            respond(
                content = "",
                status = HttpStatusCode.OK,
                headers = headersOf(
                    name = HttpHeaders.ContentType,
                    value = ContentType.Image.JPEG.toString(),
                ),
            )
        }

        val result = HttpImageFetcher(client).fetch(
            url = SAMPLE_IMAGE_URL,
            headOnly = true,
        )

        assertEquals(HttpMethod.Head, seenMethod)
        val found = assertIs<ImageFetchResult.Found>(result)
        assertEquals(0, found.bytes.size)
        assertEquals(ContentType.Image.JPEG, found.contentType)
    }

    @Test
    fun `returns missing on 404 even when client has expectSuccess`() = runTest {
        val client = mockClient {
            respond(
                content = "",
                status = HttpStatusCode.NotFound,
            )
        }

        val result = HttpImageFetcher(client).fetch(
            url = SAMPLE_IMAGE_URL,
            headOnly = false,
        )

        assertEquals(ImageFetchResult.Missing, result)
    }

    @Test
    fun `returns unavailable on server error or IO failure`() = runTest {
        val errorClient = mockClient {
            respond(
                content = "",
                status = HttpStatusCode.BadGateway,
            )
        }
        val failingClient = mockClient(expectSuccess = false) {
            throw IOException("connection reset")
        }

        assertEquals(
            ImageFetchResult.Unavailable,
            HttpImageFetcher(errorClient).fetch(
                url = SAMPLE_IMAGE_URL,
                headOnly = false,
            ),
        )
        assertEquals(
            ImageFetchResult.Unavailable,
            HttpImageFetcher(failingClient).fetch(
                url = SAMPLE_IMAGE_URL,
                headOnly = false,
            ),
        )
    }

    @Test
    fun `returns unavailable on timeout`() = runTest {
        val slowClient = mockClient(expectSuccess = false) {
            delay(15.seconds)
            respond(
                content = byteArrayOf(1, 2, 3),
                status = HttpStatusCode.OK,
            )
        }

        val result = HttpImageFetcher(slowClient).fetch(
            url = SAMPLE_IMAGE_URL,
            headOnly = false,
        )

        assertEquals(ImageFetchResult.Unavailable, result)
    }

    @Test
    fun `sends configured User-Agent header when present`() = runTest {
        var seenUserAgent: String? = null
        val client = mockClient { request ->
            seenUserAgent = request.headers[HttpHeaders.UserAgent]
            respond(
                content = byteArrayOf(1, 2, 3),
                status = HttpStatusCode.OK,
                headers = headersOf(
                    name = HttpHeaders.ContentType,
                    value = ContentType.Image.JPEG.toString(),
                ),
            )
        }

        val result = HttpImageFetcher(
            httpClient = client,
            userAgent = "CustomMetadataAgent/1.0",
        ).fetch(
            url = SAMPLE_IMAGE_URL,
            headOnly = false,
        )

        assertIs<ImageFetchResult.Found>(result)
        assertEquals("CustomMetadataAgent/1.0", seenUserAgent)
    }

    private fun TestScope.mockClient(
        expectSuccess: Boolean = true,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient = HttpClient(
        MockEngine.create {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler(handler)
        },
    ) {
        this.expectSuccess = expectSuccess
        install(HttpTimeout)
    }
}
