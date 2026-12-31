package nzbcast.jellyfin.browse.images

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

private val IMAGE_TIMEOUT = 10.seconds

/** Fetches item images over HTTP using the shared Ktor [httpClient]. */
internal class HttpImageFetcher(
    private val httpClient: HttpClient,
    private val userAgent: String? = null,
) : ImageFetcher {
    override suspend fun fetch(
        url: String,
        headOnly: Boolean,
    ): ImageFetchResult = try {
        val upstream = httpClient.request(url) {
            expectSuccess = false
            method = if (headOnly) HttpMethod.Head else HttpMethod.Get
            userAgent?.let { headers[HttpHeaders.UserAgent] = it }
            timeout {
                requestTimeoutMillis = IMAGE_TIMEOUT.inWholeMilliseconds
            }
        }

        when (upstream.status) {
            HttpStatusCode.NotFound -> ImageFetchResult.Missing
            HttpStatusCode.OK -> ImageFetchResult.Found(
                bytes = if (headOnly) ByteArray(0) else upstream.bodyAsBytes(),
                contentType = upstream.contentType() ?: ContentType.Image.JPEG,
            )
            else -> ImageFetchResult.Unavailable
        }
    } catch (_: IOException) {
        ImageFetchResult.Unavailable
    }
}
