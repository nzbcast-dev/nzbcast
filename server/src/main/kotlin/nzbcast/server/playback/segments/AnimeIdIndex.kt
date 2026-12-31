package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import nzbcast.server.LenientJson
import nzbcast.server.UserAgentSettings
import nzbcast.server.applyUserAgent
import nzbcast.server.requestTimeout
import nzbcast.shared.playback.PlayTarget
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val SERIES_TYPES = setOf("TV", "ONA")

/**
 * Resolves TMDB anime episodes to MyAnimeList ids and episode numbers (for AniSkip) and to TVDB season/episode
 * numbering (for IntroDB fallback) using Fribb's `anime-list-mini.json`, handling both TMDB season/offset layouts and
 * TVDB/episode-group season layouts. Cached in memory and optionally on disk at [cacheFile] with a [ttl] refresh
 * window and stale-while-revalidate fallback on network errors.
 */
internal class AnimeIdIndex(
    private val http: HttpClient,
    private val cacheFile: Path? = null,
    private val url: String = ANIME_LIST_URL,
    private val timeout: Duration = DEFAULT_TIMEOUT,
    private val ttl: Duration = DEFAULT_TTL,
    private val retryBackoff: Duration = DEFAULT_RETRY_BACKOFF,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val refreshScope: CoroutineScope? = null,
    private val userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class SeasonEntry(
        val myAnimeListId: Int,
        val isSeries: Boolean,
        val tmdbSeason: Int?,
        val tvdbSeason: Int?,
        val tmdbOffset: Int?,
        val tvdbOffset: Int?,
    )

    private val mutex = Mutex()
    private val refreshInFlight = AtomicBoolean(false)
    private var cachedIndex: Map<Int, List<SeasonEntry>>? = null
    private var loadedAtMillis: Long = 0L
    private var lastFailedRefreshMillis: Long = 0L

    suspend fun resolve(episode: PlayTarget.Episode): MyAnimeListEpisode? {
        val candidates = candidatesFor(episode) ?: return null

        val bySeason = resolveBySeason(
            entries = candidates,
            season = episode.season,
            episode = episode.episode,
            seasonOf = SeasonEntry::tmdbSeason,
            offsetOf = SeasonEntry::tmdbOffset,
        ) ?: resolveBySeason(
            entries = candidates,
            season = episode.season,
            episode = episode.episode,
            seasonOf = SeasonEntry::tvdbSeason,
            offsetOf = SeasonEntry::tvdbOffset,
        )
        if (bySeason != null) return bySeason

        val hasSeasonMetadata = candidates.any { (val tmdbSeason, val tvdbSeason) ->
            tmdbSeason != null || tvdbSeason != null
        }
        if (hasSeasonMetadata) return null

        return resolveByPosition(
            entries = candidates,
            season = episode.season,
            episode = episode.episode,
        )
    }

    /**
     * Maps a TMDB-numbered anime [episode] to its TVDB `(season, episode)` when the two schemes differ.
     * Returns null when the episode is unmapped, ambiguous across entries, invalid, or already uses the same numbering.
     */
    suspend fun resolveTvdbEpisode(episode: PlayTarget.Episode): PlayTarget.Episode? {
        val candidates = candidatesFor(episode) ?: return null

        val matches = matchesAtHighestOffset(
            entries = candidates,
            season = episode.season,
            episode = episode.episode,
            seasonOf = SeasonEntry::tmdbSeason,
            offsetOf = SeasonEntry::tmdbOffset,
        )

        (val tvdbSeason, val tmdbOffset, val tvdbOffset) = matches
            .distinctBy { (val tvdbSeason, val tvdbOffset) -> tvdbSeason to tvdbOffset }
            .singleOrNull()
            ?: return null

        val resolvedTvdbSeason = tvdbSeason?.takeIf { it >= 1 } ?: return null
        val resolvedTmdbOffset = tmdbOffset ?: 0
        // Without a TVDB offset on the same season, subtracting a nonzero TMDB offset would shift onto another episode.
        if (resolvedTvdbSeason == episode.season && resolvedTmdbOffset != 0 && tvdbOffset == null) return null

        val localEpisode = episode.episode - resolvedTmdbOffset
        val tvdbEpisode = localEpisode + (tvdbOffset ?: 0)
        if (tvdbEpisode < 1) return null
        if (resolvedTvdbSeason == episode.season && tvdbEpisode == episode.episode) return null

        return episode.copy(
            season = resolvedTvdbSeason,
            episode = tvdbEpisode,
        )
    }

    private suspend fun candidatesFor(episode: PlayTarget.Episode): List<SeasonEntry>? {
        if (episode.season < 1 || episode.episode < 1) return null

        val index = loadIndex() ?: return null
        val entries = index[episode.tmdbId].orEmpty()
        if (entries.isEmpty()) return null

        return entries.filter { it.isSeries }.ifEmpty { entries }
    }

    private suspend fun loadIndex(): Map<Int, List<SeasonEntry>>? {
        val staleToServe = mutex.withLock {
            val currentTime = now()
            val ttlMillis = ttl.inWholeMilliseconds

            if (cachedIndex == null) {
                val disk = readDiskCache()
                if (disk != null) {
                    cachedIndex = disk.first
                    loadedAtMillis = disk.second
                }
            }

            val existing = cachedIndex
            if (existing != null && currentTime - loadedAtMillis < ttlMillis) {
                return existing
            }
            if (currentTime - lastFailedRefreshMillis < retryBackoff.inWholeMilliseconds) {
                return existing
            }
            if (existing != null && refreshScope != null) {
                scheduleBackgroundRefresh()
                return existing
            }

            // Cold start (or no background refresh scope): refresh inline under the lock.
            publish(
                fetched = fetchIndex(),
                currentTime = currentTime,
            )
        }
        return staleToServe
    }

    private fun scheduleBackgroundRefresh() {
        val scope = refreshScope ?: return
        if (!refreshInFlight.compareAndSet(false, true)) return
        scope.launch {
            try {
                val startedAt = now()
                val fetched = fetchIndex()
                mutex.withLock {
                    publish(
                        fetched = fetched,
                        currentTime = startedAt,
                    )
                }
            } finally {
                refreshInFlight.set(false)
            }
        }
    }

    private suspend fun fetchIndex(): Map<Int, List<SeasonEntry>>? {
        val fetchedText = fetchRemoteJson() ?: return null
        val parsed = withContext(ioDispatcher) { parseIndex(fetchedText) } ?: return null
        writeDiskCache(fetchedText)
        return parsed
    }

    private fun publish(
        fetched: Map<Int, List<SeasonEntry>>?,
        currentTime: Long,
    ): Map<Int, List<SeasonEntry>>? {
        if (fetched != null) {
            cachedIndex = fetched
            loadedAtMillis = currentTime
            return fetched
        }
        lastFailedRefreshMillis = currentTime
        return cachedIndex
    }

    private suspend fun fetchRemoteJson(): String? {
        return try {
            val response = http.get(url) {
                requestTimeout(timeout)
                applyUserAgent(userAgent)
            }
            if (!response.status.isSuccess()) return null
            response.bodyAsText()
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    private suspend fun readDiskCache(): Pair<Map<Int, List<SeasonEntry>>, Long>? {
        val file = cacheFile ?: return null
        return withContext(ioDispatcher) {
            if (!file.exists()) return@withContext null
            try {
                val modifiedMillis = Files.getLastModifiedTime(file).toMillis()
                val parsed = parseIndex(file.readText()) ?: return@withContext null
                parsed to modifiedMillis
            } catch (_: Exception) {
                null
            }
        }
    }

    private suspend fun writeDiskCache(json: String) {
        val file = cacheFile ?: return
        withContext(ioDispatcher) {
            try {
                file.parent?.let { Files.createDirectories(it) }
                val temp = file.resolveSibling("${file.fileName}.tmp")
                temp.writeText(json)
                Files.move(
                    temp,
                    file,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                // Disk caching is best-effort; the parsed index is already in memory.
            }
        }
    }

    private fun parseIndex(json: String): Map<Int, List<SeasonEntry>>? {
        val array = try {
            LenientJson.parseToJsonElement(json) as? JsonArray
        } catch (_: Exception) {
            null
        } ?: return null

        val result = buildMap {
            for (element in array) {
                val entry = try {
                    LenientJson.decodeFromJsonElement<AnimeListEntry>(element)
                } catch (_: Exception) {
                    continue
                }
                val myAnimeListId = entry.myAnimeListId ?: continue
                val tmdbId = entry.tmdbTvId ?: continue
                val isSeries = entry.type == null || entry.type.uppercase() in SERIES_TYPES
                getOrPut(tmdbId) { mutableListOf() }.add(
                    SeasonEntry(
                        myAnimeListId = myAnimeListId,
                        isSeries = isSeries,
                        tmdbSeason = entry.tmdbSeason,
                        tvdbSeason = entry.tvdbSeason,
                        tmdbOffset = entry.tmdbEpisodeOffset,
                        tvdbOffset = entry.tvdbEpisodeOffset,
                    ),
                )
            }
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private fun matchesAtHighestOffset(
        entries: List<SeasonEntry>,
        season: Int,
        episode: Int,
        seasonOf: (SeasonEntry) -> Int?,
        offsetOf: (SeasonEntry) -> Int?,
    ): List<SeasonEntry> {
        val matching = entries
            .filter { seasonOf(it) == season }
            .filter { (offsetOf(it) ?: 0) < episode }

        val maxOffset = matching.maxOfOrNull { offsetOf(it) ?: 0 } ?: return emptyList()

        return matching.filter { (offsetOf(it) ?: 0) == maxOffset }
    }

    private fun resolveBySeason(
        entries: List<SeasonEntry>,
        season: Int,
        episode: Int,
        seasonOf: (SeasonEntry) -> Int?,
        offsetOf: (SeasonEntry) -> Int?,
    ): MyAnimeListEpisode? {
        val match = matchesAtHighestOffset(
            entries = entries,
            season = season,
            episode = episode,
            seasonOf = seasonOf,
            offsetOf = offsetOf,
        ).firstOrNull() ?: return null

        val offset = offsetOf(match) ?: 0

        return MyAnimeListEpisode(
            myAnimeListId = match.myAnimeListId,
            episodeNumber = episode - offset,
        )
    }

    private fun resolveByPosition(
        entries: List<SeasonEntry>,
        season: Int,
        episode: Int,
    ): MyAnimeListEpisode? {
        val myAnimeListId = entries
            .map { it.myAnimeListId }
            .distinct()
            .getOrNull(season - 1)
            ?: return null
        return MyAnimeListEpisode(
            myAnimeListId = myAnimeListId,
            episodeNumber = episode,
        )
    }

    companion object {
        internal const val ANIME_LIST_CACHE_FILE_NAME = "anime-list-mini.json"
        private const val ANIME_LIST_URL =
            "https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-mini.json"
        private val DEFAULT_TIMEOUT: Duration = 15.seconds
        private val DEFAULT_TTL: Duration = 24.hours
        private val DEFAULT_RETRY_BACKOFF: Duration = 5.minutes
    }
}
