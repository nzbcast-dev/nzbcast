package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import kotlinx.coroutines.CoroutineScope
import nzbcast.api.MediaSegment
import nzbcast.server.fetchJsonOrNull
import nzbcast.shared.playback.PlayTarget
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Fetches anime opening, ending, and recap timestamps from AniSkip, resolving TMDB episodes to MyAnimeList ids and
 * episode numbers via [AnimeIdIndex]. Never fails playback: network errors or timeouts return an empty list.
 */
internal class AniSkipClient(
    private val http: HttpClient,
    private val animeIdIndex: AnimeIdIndex,
    private val timeout: Duration = DEFAULT_TIMEOUT,
) {
    constructor(
        http: HttpClient,
        cacheFile: Path? = null,
        refreshScope: CoroutineScope? = null,
        timeout: Duration = DEFAULT_TIMEOUT,
    ) : this(
        http = http,
        animeIdIndex = AnimeIdIndex(
            http = http,
            cacheFile = cacheFile,
            refreshScope = refreshScope,
        ),
        timeout = timeout,
    )

    private val segmentsByEpisode = ConcurrentHashMap<PlayTarget.Episode, List<MediaSegment>>()

    suspend fun segments(
        episode: PlayTarget.Episode,
        durationSeconds: Double,
    ): List<MediaSegment> {
        segmentsByEpisode[episode]?.let { return it }

        val resolved = animeIdIndex.resolve(episode) ?: return emptyList()

        val fetched = fetchSkipTimes(
            myAnimeListId = resolved.myAnimeListId,
            episodeNumber = resolved.episodeNumber,
            durationSeconds = durationSeconds,
        ) ?: return emptyList()

        segmentsByEpisode[episode] = fetched
        return fetched
    }

    private suspend fun fetchSkipTimes(
        myAnimeListId: Int,
        episodeNumber: Int,
        durationSeconds: Double,
    ): List<MediaSegment>? = http.fetchJsonOrNull<AniSkipResponse, List<MediaSegment>>(
        url = "$ANISKIP_URL/$myAnimeListId/$episodeNumber",
        timeout = timeout,
        onNotFound = emptyList(),
        request = {
            for (type in SKIP_TYPES) {
                parameter(
                    key = QUERY_TYPES,
                    value = type,
                )
            }
            parameter(
                key = QUERY_EPISODE_LENGTH,
                value = durationSeconds.coerceAtLeast(0.0),
            )
        },
        transform = AniSkipResponse::toMediaSegments,
    )

    companion object {
        private const val ANISKIP_URL = "https://api.aniskip.com/v2/skip-times"
        private const val QUERY_TYPES = "types"
        private const val QUERY_EPISODE_LENGTH = "episodeLength"
        private val SKIP_TYPES = listOf("op", "ed", "mixed-op", "mixed-ed", "recap")
        private val DEFAULT_TIMEOUT: Duration = 5.seconds
    }
}
