package nzbcast.jellyfin.browse.images

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

private val IMAGE_TIMEOUT = 10.seconds

/** Fetches item images over HTTP using the shared Ktor [httpClient]. */
internal class HttpImageFetcher(
    private val httpClient: HttpClient,
) : ImageFetcher {
    override suspend fun fetch(
        url: String,
        headOnly: Boolean,
    ): ImageFetchResult {
        val upstream = try {
            withTimeout(IMAGE_TIMEOUT) {
                httpClient.request(url) {
                    expectSuccess = false
                    method = if (headOnly) HttpMethod.Head else HttpMethod.Get
                }
            }
        } catch (_: TimeoutCancellationException) {
            return ImageFetchResult.Unavailable
        } catch (_: IOException) {
            return ImageFetchResult.Unavailable
        }

        return when (upstream.status) {
            HttpStatusCode.NotFound -> ImageFetchResult.Missing
            HttpStatusCode.OK -> ImageFetchResult.Found(
                bytes = if (headOnly) ByteArray(0) else upstream.bodyAsBytes(),
                contentType = upstream.contentType() ?: ContentType.Image.JPEG,
            )
            else -> ImageFetchResult.Unavailable
        }
    }
}
