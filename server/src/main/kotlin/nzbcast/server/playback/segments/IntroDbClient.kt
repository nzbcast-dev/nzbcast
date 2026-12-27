package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import nzbcast.api.MediaSegment
import nzbcast.shared.playback.PlayTarget
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Fetches community-timed intro, recap, and outro spans from IntroDB by IMDb id. Never fails playback: network errors
 * or timeouts return an empty list.
 */
internal class IntroDbClient(
    private val http: HttpClient,
    private val timeout: Duration = DEFAULT_TIMEOUT,
) {
    private data class CacheKey(
        val imdbId: String,
        val target: PlayTarget,
    )

    private val cache = ConcurrentHashMap<CacheKey, List<MediaSegment>>()

    suspend fun segments(
        imdbId: String,
        target: PlayTarget,
    ): List<MediaSegment> {
        val key = CacheKey(
            imdbId = imdbId,
            target = target,
        )
        cache[key]?.let { return it }

        val fetched = fetch(
            imdbId = imdbId,
            target = target,
        ) ?: return emptyList()

        cache[key] = fetched
        return fetched
    }

    private suspend fun fetch(
        imdbId: String,
        target: PlayTarget,
    ): List<MediaSegment>? = try {
        withContext(http.engine.dispatcher) {
            withTimeout(timeout) {
                val response = http.get(SEGMENTS_URL) {
                    parameter(
                        key = QUERY_IMDB_ID,
                        value = imdbId,
                    )
                    when (target) {
                        is PlayTarget.Episode -> {
                            parameter(
                                key = QUERY_SEASON,
                                value = target.season,
                            )
                            parameter(
                                key = QUERY_EPISODE,
                                value = target.episode,
                            )
                        }
                        is PlayTarget.Movie -> parameter(
                            key = QUERY_IS_MOVIE,
                            value = true,
                        )
                    }
                }

                if (response.status == HttpStatusCode.NotFound) return@withTimeout emptyList()
                if (!response.status.isSuccess()) return@withTimeout null

                val body = response.bodyAsText()
                val parsed = runCatching {
                    RESPONSE_JSON.decodeFromString<IntroDbResponse>(body)
                }.getOrNull() ?: return@withTimeout null

                parsed.toMediaSegments()
            }
        }
    } catch (exception: ResponseException) {
        if (exception.response.status == HttpStatusCode.NotFound) emptyList() else null
    } catch (_: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val SEGMENTS_URL = "https://api.introdb.app/segments"
        private const val QUERY_IMDB_ID = "imdb_id"
        private const val QUERY_SEASON = "season"
        private const val QUERY_EPISODE = "episode"
        private const val QUERY_IS_MOVIE = "is_movie"
        private val DEFAULT_TIMEOUT: Duration = 5.seconds
        private val RESPONSE_JSON = Json { ignoreUnknownKeys = true }
    }
}
