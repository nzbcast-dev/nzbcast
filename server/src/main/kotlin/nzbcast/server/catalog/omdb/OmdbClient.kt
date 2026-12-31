package nzbcast.server.catalog.omdb

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.asCache
import com.sksamuel.aedile.core.expireAfterWrite
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.parameter
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import nzbcast.server.LenientJson
import nzbcast.server.UserAgentSettings
import nzbcast.server.applyUserAgent
import nzbcast.server.catalog.ConnectionCheck
import nzbcast.server.catalog.ConnectionCheckFailed
import nzbcast.server.catalog.ConnectionCheckOk
import nzbcast.server.fetchJsonOrNull
import nzbcast.server.getStatusAndBody
import nzbcast.server.library.OmdbRatingsStore
import nzbcast.server.logs.redactedMessage
import nzbcast.server.millisTicker
import nzbcast.server.requestTimeout
import nzbcast.shared.catalog.Ratings
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/**
 * Rotten Tomatoes and IMDb scores by IMDb id. OMDb only takes its key as a query parameter. [http] is the server's
 * shared client, which parses JSON whatever its content type, as OMDb answers some errors with text/html.
 */
class OmdbClient(
    private val apiKey: String,
    private val http: HttpClient,
    private val store: OmdbRatingsStore,
    private val userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
    clock: () -> Long = System::currentTimeMillis,
) {
    private val cache = Caffeine.newBuilder()
        .maximumSize(MAX_MEMORY_ENTRIES)
        .expireAfterWrite(MEMORY_CACHE_TTL)
        .ticker(millisTicker(clock))
        .asCache<String, Ratings?>()

    /** Never fails the caller: missing or unreachable scores come back as nulls. Only valid answers are cached. */
    suspend fun ratings(imdbId: String): Ratings = cache.get(imdbId) {
        storeOrNull { store.find(imdbId) } ?: fetchAndSave(imdbId)
    } ?: NO_RATINGS

    private suspend fun fetchAndSave(imdbId: String): Ratings? {
        val fetched = fetchRatings(imdbId) ?: return null
        storeOrNull {
            store.save(
                imdbId = imdbId,
                ratings = fetched,
            )
        }
        return fetched
    }

    private suspend fun fetchRatings(imdbId: String): Ratings? = http.fetchJsonOrNull<OmdbResponse, Ratings?>(
        url = OMDB_URL,
        timeout = FETCH_TIMEOUT,
        onNotFound = null,
        request = {
            applyUserAgent(userAgent)
            parameter(
                key = QUERY_IMDB_ID,
                value = imdbId,
            )
            parameter(
                key = QUERY_API_KEY,
                value = apiKey,
            )
        },
        transform = { parsed ->
            parsed
                .takeIf {
                    it.response.equals(
                        other = RESPONSE_TRUE,
                        ignoreCase = true,
                    )
                }
                ?.toRatings()
        },
    )

    /** A cache that cannot be read or written only costs another OMDb call. */
    private suspend fun <T> storeOrNull(block: suspend () -> T): T? = try {
        block()
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val OMDB_URL = "https://www.omdbapi.com/"
        private const val SAMPLE_IMDB_ID = "tt0111161"
        private const val QUERY_IMDB_ID = "i"
        private const val QUERY_API_KEY = "apikey"
        private const val RESPONSE_TRUE = "True"
        private const val RESPONSE_FALSE = "False"
        private const val MAX_MEMORY_ENTRIES = 2_000L
        private val MEMORY_CACHE_TTL: Duration = 1.days
        private val FETCH_TIMEOUT: Duration = 10.seconds
        val VERIFY_TIMEOUT: Duration = 10.seconds

        /** Checks whether [apiKey] is accepted by OMDb without touching the ratings cache. */
        suspend fun verify(
            apiKey: String,
            http: HttpClient,
            userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
            timeout: Duration = VERIFY_TIMEOUT,
        ): ConnectionCheck {
            return try {
                val [status, body] = http.getStatusAndBody(OMDB_URL) {
                    requestTimeout(timeout)
                    applyUserAgent(userAgent)
                    parameter(
                        key = QUERY_IMDB_ID,
                        value = SAMPLE_IMDB_ID,
                    )
                    parameter(
                        key = QUERY_API_KEY,
                        value = apiKey,
                    )
                }
                val parsed = runCatching { LenientJson.decodeFromString<OmdbResponse>(body) }.getOrNull()
                if (!status.isSuccess()) {
                    val error = parsed?.error?.takeIf { it.isNotBlank() }
                    val message = when {
                        error != null -> error
                        status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden ->
                            "OMDb rejected the API key (HTTP ${status.value})."
                        else -> "OMDb returned HTTP ${status.value}."
                    }
                    return ConnectionCheckFailed(message = message)
                }
                when {
                    parsed?.response.equals(
                        other = RESPONSE_TRUE,
                        ignoreCase = true,
                    ) -> ConnectionCheckOk(message = "OMDb API key verified.")
                    parsed?.response.equals(
                        other = RESPONSE_FALSE,
                        ignoreCase = true,
                    ) -> ConnectionCheckFailed(message = parsed?.error ?: "OMDb rejected the API key.")
                    else -> ConnectionCheckFailed(message = "Unexpected response from OMDb.")
                }
            } catch (_: HttpRequestTimeoutException) {
                ConnectionCheckFailed(message = "Timed out reaching OMDb after ${timeout.inWholeSeconds}s.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                ConnectionCheckFailed(message = "OMDb unreachable: ${exception.redactedMessage()}")
            }
        }
    }
}

val NO_RATINGS = Ratings(
    rottenTomatoesPercent = null,
    imdbRating = null,
)
