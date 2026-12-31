package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import nzbcast.api.MediaSegment
import nzbcast.server.UserAgentSettings
import nzbcast.server.applyUserAgent
import nzbcast.server.fetchJsonOrNull
import nzbcast.shared.playback.PlayTarget
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Fetches community-timed intro, recap, and outro spans from IntroDB by IMDb id. Never fails playback: returns an
 * empty list when no segments exist, or null on network errors or timeouts so callers can avoid redundant retries.
 */
internal class IntroDbClient(
    private val http: HttpClient,
    private val timeout: Duration = DEFAULT_TIMEOUT,
    private val userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
) {
    private data class CacheKey(
        val imdbId: String,
        val episode: PlayTarget.Episode,
    )

    private val cache = ConcurrentHashMap<CacheKey, List<MediaSegment>>()

    suspend fun segments(
        imdbId: String,
        episode: PlayTarget.Episode,
    ): List<MediaSegment>? {
        val key = CacheKey(
            imdbId = imdbId,
            episode = episode,
        )
        cache[key]?.let { return it }

        val fetched = fetch(
            imdbId = imdbId,
            episode = episode,
        ) ?: return null

        cache[key] = fetched
        return fetched
    }

    private suspend fun fetch(
        imdbId: String,
        episode: PlayTarget.Episode,
    ): List<MediaSegment>? = http.fetchJsonOrNull<IntroDbResponse, List<MediaSegment>>(
        url = SEGMENTS_URL,
        timeout = timeout,
        onNotFound = emptyList(),
        request = {
            applyUserAgent(userAgent)
            parameter(
                key = QUERY_IMDB_ID,
                value = imdbId,
            )
            parameter(
                key = QUERY_SEASON,
                value = episode.season,
            )
            parameter(
                key = QUERY_EPISODE,
                value = episode.episode,
            )
        },
        transform = IntroDbResponse::toMediaSegments,
    )

    companion object {
        private const val SEGMENTS_URL = "https://api.introdb.app/segments"
        private const val QUERY_IMDB_ID = "imdb_id"
        private const val QUERY_SEASON = "season"
        private const val QUERY_EPISODE = "episode"
        private val DEFAULT_TIMEOUT: Duration = 5.seconds
    }
}
