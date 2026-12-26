package nzbcast.jellyfin.browse

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

private val IMAGE_TIMEOUT: Duration = Duration.ofSeconds(10)

/** Fetches item images over HTTP using one shared [httpClient]. */
internal class HttpImageFetcher(
    private val httpClient: HttpClient = defaultImageHttpClient(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ImageFetcher {
    override suspend fun fetch(
        url: String,
        headOnly: Boolean,
    ): ImageFetchResult {
        val builder = HttpRequest.newBuilder(URI.create(url)).timeout(IMAGE_TIMEOUT)
        val request = if (headOnly) {
            builder.method(
                HttpMethod.Head.value,
                HttpRequest.BodyPublishers.noBody(),
            ).build()
        } else {
            builder.GET().build()
        }

        val upstream = try {
            withContext(dispatcher) {
                httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofByteArray(),
                )
            }
        } catch (_: IOException) {
            return ImageFetchResult.Unavailable
        }

        return when (upstream.statusCode()) {
            HttpStatusCode.NotFound.value -> ImageFetchResult.Missing
            HttpStatusCode.OK.value -> ImageFetchResult.Found(
                bytes = upstream.body(),
                contentType = upstream.headers()
                    .firstValue(HttpHeaders.ContentType)
                    .map(ContentType::parse)
                    .orElse(null)
                    ?: ContentType.Image.JPEG,
            )
            else -> ImageFetchResult.Unavailable
        }
    }
}

internal fun defaultImageHttpClient(): HttpClient = HttpClient.newBuilder()
    .connectTimeout(IMAGE_TIMEOUT)
    .followRedirects(HttpClient.Redirect.NORMAL)
    .build()
