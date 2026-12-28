package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import nzbcast.api.MediaSegment
import nzbcast.server.fetchJsonOrNull
import nzbcast.shared.playback.PlayTarget
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Fetches anime opening, ending, and recap timestamps from AniSkip, resolving TMDB show ids to MyAnimeList ids via
 * Anime Relations Mapping (`arm.haglund.dev`). Never fails playback: network errors or timeouts return an empty list.
 */
internal class AniSkipClient(
    private val http: HttpClient,
    private val timeout: Duration = DEFAULT_TIMEOUT,
) {
    private val malIdsByTmdb = ConcurrentHashMap<Int, List<Int>>()
    private val segmentsByEpisode = ConcurrentHashMap<PlayTarget.Episode, List<MediaSegment>>()

    suspend fun segments(
        episode: PlayTarget.Episode,
        durationSeconds: Double,
    ): List<MediaSegment> {
        segmentsByEpisode[episode]?.let { return it }

        val malId = malIdForSeason(
            tmdbId = episode.tmdbId,
            season = episode.season,
        ) ?: return emptyList()

        val fetched = fetchSkipTimes(
            malId = malId,
            episodeNumber = episode.episode,
            durationSeconds = durationSeconds,
        ) ?: return emptyList()

        segmentsByEpisode[episode] = fetched
        return fetched
    }

    private suspend fun malIdForSeason(
        tmdbId: Int,
        season: Int,
    ): Int? {
        if (season < 1) return null

        val malIds = malIdsByTmdb[tmdbId] ?: fetchMalIds(tmdbId)?.also { malIdsByTmdb[tmdbId] = it } ?: return null
        return malIds.getOrNull(season - 1)
    }

    private suspend fun fetchMalIds(tmdbId: Int): List<Int>? = http.fetchJsonOrNull<List<AnimeIdMapping>, List<Int>>(
        url = ANIME_ID_MAPPING_URL,
        timeout = timeout,
        onNotFound = emptyList(),
        request = {
            parameter(
                key = QUERY_ID,
                value = tmdbId,
            )
        },
        transform = { mappings -> mappings.mapNotNull { it.myAnimeListId }.distinct() },
    )

    private suspend fun fetchSkipTimes(
        malId: Int,
        episodeNumber: Int,
        durationSeconds: Double,
    ): List<MediaSegment>? = http.fetchJsonOrNull<AniSkipResponse, List<MediaSegment>>(
        url = "$ANISKIP_URL/$malId/$episodeNumber",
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
        private const val ANIME_ID_MAPPING_URL = "https://arm.haglund.dev/api/v2/themoviedb"
        private const val ANISKIP_URL = "https://api.aniskip.com/v2/skip-times"
        private const val QUERY_ID = "id"
        private const val QUERY_TYPES = "types"
        private const val QUERY_EPISODE_LENGTH = "episodeLength"
        private val SKIP_TYPES = listOf("op", "ed", "mixed-op", "mixed-ed", "recap")
        private val DEFAULT_TIMEOUT: Duration = 5.seconds
    }
}
