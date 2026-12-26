package nzbcast.jellyfin.browse

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import nzbcast.jellyfin.browse.images.HttpImageFetcher
import nzbcast.jellyfin.browse.images.ImageFetchResult
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val SAMPLE_IMAGE_URL = "https://image.tmdb.org/t/p/w500/sample.jpg"

class HttpImageFetcherTest {
    @Test
    fun returnsImageBytesAndContentTypeOnOkGet() = runBlocking {
        val payload = byteArrayOf(1, 2, 3, 4)
        var seenMethod: HttpMethod? = null
        val client = HttpClient(
            MockEngine { request ->
                seenMethod = request.method
                respond(
                    content = payload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = ContentType.Image.PNG.toString(),
                    ),
                )
            },
        ) {
            expectSuccess = true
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
    fun returnsEmptyBytesAndContentTypeOnOkHead() = runBlocking {
        var seenMethod: HttpMethod? = null
        val client = HttpClient(
            MockEngine { request ->
                seenMethod = request.method
                respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = ContentType.Image.JPEG.toString(),
                    ),
                )
            },
        ) {
            expectSuccess = true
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
    fun returnsMissingOnNotFoundEvenWhenClientHasExpectSuccess() = runBlocking {
        val client = HttpClient(
            MockEngine {
                respond(
                    content = "",
                    status = HttpStatusCode.NotFound,
                )
            },
        ) {
            expectSuccess = true
        }

        val result = HttpImageFetcher(client).fetch(
            url = SAMPLE_IMAGE_URL,
            headOnly = false,
        )

        assertEquals(ImageFetchResult.Missing, result)
    }

    @Test
    fun returnsUnavailableOnServerErrorOrIoFailure() = runBlocking {
        val errorClient = HttpClient(
            MockEngine {
                respond(
                    content = "",
                    status = HttpStatusCode.BadGateway,
                )
            },
        ) {
            expectSuccess = true
        }
        val failingClient = HttpClient(
            MockEngine {
                throw IOException("connection reset")
            },
        )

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
}
