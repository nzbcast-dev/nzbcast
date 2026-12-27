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

    private suspend fun fetchMalIds(tmdbId: Int): List<Int>? = try {
        withContext(http.engine.dispatcher) {
            withTimeout(timeout) {
                val response = http.get(ANIME_ID_MAPPING_URL) {
                    parameter(
                        key = QUERY_ID,
                        value = tmdbId,
                    )
                }

                if (response.status == HttpStatusCode.NotFound) return@withTimeout emptyList()
                if (!response.status.isSuccess()) return@withTimeout null

                val body = response.bodyAsText()
                val parsed = runCatching {
                    RESPONSE_JSON.decodeFromString<List<AnimeIdMapping>>(body)
                }.getOrNull() ?: return@withTimeout null

                parsed.mapNotNull { it.myAnimeListId }.distinct()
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

    private suspend fun fetchSkipTimes(
        malId: Int,
        episodeNumber: Int,
        durationSeconds: Double,
    ): List<MediaSegment>? = try {
        withContext(http.engine.dispatcher) {
            withTimeout(timeout) {
                val response = http.get("$ANISKIP_URL/$malId/$episodeNumber") {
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
                }

                if (response.status == HttpStatusCode.NotFound) return@withTimeout emptyList()
                if (!response.status.isSuccess()) return@withTimeout null

                val body = response.bodyAsText()
                val parsed = runCatching {
                    RESPONSE_JSON.decodeFromString<AniSkipResponse>(body)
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
        private const val ANIME_ID_MAPPING_URL = "https://arm.haglund.dev/api/v2/themoviedb"
        private const val ANISKIP_URL = "https://api.aniskip.com/v2/skip-times"
        private const val QUERY_ID = "id"
        private const val QUERY_TYPES = "types"
        private const val QUERY_EPISODE_LENGTH = "episodeLength"
        private val SKIP_TYPES = listOf("op", "ed", "mixed-op", "mixed-ed", "recap")
        private val DEFAULT_TIMEOUT: Duration = 5.seconds
        private val RESPONSE_JSON = Json { ignoreUnknownKeys = true }
    }
}
