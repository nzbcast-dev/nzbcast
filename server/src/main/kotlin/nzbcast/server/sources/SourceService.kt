package nzbcast.server.sources

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.asCache
import com.sksamuel.aedile.core.expireAfterAccess
import com.sksamuel.aedile.core.expireAfterWrite
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import nzbcast.api.Outcome
import nzbcast.server.EpisodeNumber
import nzbcast.server.UpstreamService
import nzbcast.server.catalog.AnimeSeasonLayout
import nzbcast.server.catalog.AnimeSeasonResolver
import nzbcast.server.catalog.LayoutLookup
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.catalog.tmdb.TmdbDetail
import nzbcast.server.catalog.tmdb.releaseOrdering
import nzbcast.server.instantTicker
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.logs.redactedMessage
import nzbcast.server.stats.StatsCollector
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

private val logger = KotlinLogging.logger {}
private val SEARCH_CACHE_TTL = 10.minutes
private const val MAX_SEARCH_CACHE_ENTRIES = 512L
private val ITEMS_BY_ID_TTL = 24.hours
private const val MAX_ITEMS_BY_ID = 50_000L
private const val MAX_ORIGINAL_LANGUAGES = 4_000L

class SourceService(
    private val tmdb: TmdbClient,
    /** Searched together, their results merged; see [mergeResults]. */
    private val indexers: List<NewznabClient>,
    /** The Audio setting; null plays each title in its original language. */
    private val language: () -> Language?,
    private val failedReleases: FailedReleaseStore,
    private val seriesReleaseGroups: SeriesReleaseGroupStore,
    private val clampReleaseGroups: Boolean = true,
    private val ranking: RankingPreferences = RankingPreferences.DEFAULT,
    private val animeSeasons: AnimeSeasonResolver? = null,
    private val seriesTracks: SeriesTrackSelectionStore? = null,
    private val rememberAudioSelections: () -> Boolean = { true },
    private val stats: StatsCollector? = null,
    clock: () -> Instant = Instant::now,
) {
    // Filled by each listing, which every play and the source picker start with, so it need not survive a restart.
    private val itemsById = Caffeine.newBuilder()
        .maximumSize(MAX_ITEMS_BY_ID)
        .expireAfterAccess(ITEMS_BY_ID_TTL)
        .build<String, NewznabItem>()

    private val searchCache = Caffeine.newBuilder()
        .maximumSize(MAX_SEARCH_CACHE_ENTRIES)
        .expireAfterWrite(SEARCH_CACHE_TTL)
        .ticker(instantTicker(clock))
        .asCache<PlayTarget, Search>()

    // Kept longer than SEARCH_CACHE_TTL so track selection on an active stream still knows the original language.
    private val originalLanguages = Caffeine.newBuilder()
        .maximumSize(MAX_ORIGINAL_LANGUAGES)
        .expireAfterAccess(ITEMS_BY_ID_TTL)
        .build<PlayTarget, String>()

    /** An indexer search for a title or episode, with TMDB's code for the language it was made in and runtime. */
    private class Search(
        val items: List<NewznabItem>,
        val originalLanguage: String?,
        val runtimeMinutes: Int?,
    )

    /** Carries [unavailable] out of the cache loader without a stack trace, since Caffeine logs failed async loads. */
    private class SearchUnavailableException(
        val unavailable: Outcome.Unavailable,
    ) : Exception(null, null, false, false)

    suspend fun sources(
        target: PlayTarget,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): Outcome<List<Source>> {
        val search = when (val outcome = cachedSearch(target)) {
            is Outcome.Ok -> outcome.value
            is Outcome.Unavailable -> return outcome
        }

        search.items.forEach { itemsById.put(it.guid, it) }
        val original = search.originalLanguage
        val originalAsLanguage = Language.entries.firstOrNull { it.code == original }
        val preferredLanguage = preferredAudioLanguage(
            target = target,
            originalLanguage = original,
        )
        val preferredGroup = if (clampReleaseGroups) {
            (target as? PlayTarget.Episode)?.let { seriesReleaseGroups.groupFor(it.tmdbId) }
        } else {
            null
        }

        return Outcome.Ok(
            rankSources(
                items = search.items,
                failedIds = failedReleases.all(),
                now = ZonedDateTime.now(),
                language = preferredLanguage ?: originalAsLanguage,
                // A remembered dub only reorders: releases the global setting would accept stay in the list.
                fallbackLanguage = language() ?: originalAsLanguage,
                // Untagged releases carry the original audio.
                untaggedFits = preferredLanguage == null || preferredLanguage.code == original,
                preferredReleaseGroup = preferredGroup,
                ranking = ranking,
                client = client,
                runtimeMinutes = search.runtimeMinutes,
            ),
        )
    }

    /**
     * Effective preferred audio language for [target]: a remembered series audio language takes precedence over the
     * global Audio setting (returning null when it matches the title's [originalLanguage] so untagged releases rank
     * first).
     */
    private suspend fun preferredAudioLanguage(
        target: PlayTarget,
        originalLanguage: String?,
    ): Language? {
        val globalLanguage = language()
        if (target !is PlayTarget.Episode || !rememberAudioSelections()) return globalLanguage

        val remembered = seriesTracks?.selectionFor(target.tmdbId)?.audioLanguage ?: return globalLanguage
        val rememberedCodes = equivalentTrackCodes(remembered)
        if (originalLanguage != null && trackCodes(originalLanguage).any { it in rememberedCodes }) return null

        return Language.fromTrackCode(remembered) ?: globalLanguage
    }

    /**
     * Long-running anime is often numbered continuously ("Long Series - 1100", or "S22E1100"), which the indexer's
     * season and episode search misses or finds only a few of. Searches the title and that number, keeping only
     * releases that name it.
     * Specials (season 0) have no absolute number.
     */
    private suspend fun animeByAbsoluteNumber(
        show: TmdbDetail,
        target: PlayTarget.Episode,
        /** The episode's number in the seasons releases use, when TMDB numbers it otherwise. */
        release: Pair<Int, Int>?,
    ): List<NewznabItem> {
        if (!show.isAnime || target.season < 1) return emptyList()
        val absolute = show.absoluteEpisode(
            season = target.season,
            episode = target.episode,
        )
        return fromAll { it.text("${show.name.orEmpty()} $absolute") }
            .filter {
                namesEpisode(
                    title = it.title,
                    showName = show.name.orEmpty(),
                    season = target.season,
                    episode = target.episode,
                    absolute = absolute,
                ) || release != null && namesEpisode(
                    title = it.title,
                    showName = show.name.orEmpty(),
                    season = release.first,
                    episode = release.second,
                    absolute = 0, // the absolute number was matched above, against TMDB's numbering
                )
            }
    }

    /**
     * For anime TMDB keeps in one long season, where [target] falls in the seasons releases use, from the show's
     * episode groups (for example, S01E25 mapping to S02E01). Null for other shows, or when TMDB cannot say.
     */
    private suspend fun animeReleaseNumber(
        show: TmdbDetail,
        target: PlayTarget.Episode,
    ): Pair<Int, Int>? {
        if (!show.isAnime || target.season < 1) return null
        return try {
            val ordering = tmdb.episodeGroups(target.tmdbId).results.releaseOrdering() ?: return null
            tmdb.episodeGroup(ordering.id).releaseNumber(
                season = target.season,
                episode = target.episode,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            logger.error { "TMDB episode groups failed for ${show.name}: ${exception.message}" }
            null
        }
    }

    /** Populates the search cache for [target] ahead of playback, sharing any in-flight search. */
    suspend fun warm(target: PlayTarget) {
        cachedSearch(target)
    }

    /**
     * The indexer's results for [target], reused for [SEARCH_CACHE_TTL] so pre-warming and retries skip duplicate
     * indexer calls. Ranking is redone each time, as failures and release group preferences change it.
     */
    private suspend fun cachedSearch(target: PlayTarget): Outcome<Search> {
        var fetched = false
        val result = try {
            val search = searchCache.get(target) {
                fetched = true
                when (val outcome = fetchSearch(target)) {
                    is Outcome.Ok -> outcome.value
                    is Outcome.Unavailable -> throw SearchUnavailableException(outcome)
                }
            }
            Outcome.Ok(search)
        } catch (exception: SearchUnavailableException) {
            exception.unavailable
        }

        stats?.recordSearch(cacheHit = result is Outcome.Ok && !fetched)
        return result
    }

    private suspend fun fetchSearch(target: PlayTarget): Outcome<Search> {
        val detail = try {
            when (target) {
                is PlayTarget.Movie -> tmdb.movie(target.tmdbId)
                is PlayTarget.Episode -> tmdb.show(target.tmdbId)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            return unavailable(
                service = UpstreamService.TMDB,
                exception = exception,
            )
        }

        val layout = if (target is PlayTarget.Episode && detail.isAnime && target.season >= 1 && animeSeasons != null) {
            when (val lookup = animeSeasons.lookup(detail)) {
                is LayoutLookup.Ready -> lookup.layout
                is LayoutLookup.Failed -> return Outcome.Unavailable(
                    service = UpstreamService.TMDB,
                    reason = lookup.reason,
                )
            }
        } else {
            null
        }

        val items = try {
            search(
                target = target,
                detail = detail,
                layout = layout,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            return unavailable(
                service = UpstreamService.INDEXER,
                exception = exception,
            )
        }

        detail.originalLanguage?.let { originalLanguages.put(target, it) }
        val runtimeMinutes = when (target) {
            is PlayTarget.Movie -> detail.runtime?.takeIf { it > 0 }
            is PlayTarget.Episode -> detail.episodeRunTime.firstOrNull { it > 0 }
        }

        return Outcome.Ok(
            Search(
                items = items,
                originalLanguage = detail.originalLanguage,
                runtimeMinutes = runtimeMinutes,
            ),
        )
    }

    private fun unavailable(
        service: String,
        exception: Exception,
    ) = Outcome.Unavailable(
        service = service,
        reason = exception.redactedMessage(),
    )

    /** Releases for [target], whose TMDB [detail] is given; none for a title without an IMDb or TVDB id. */
    private suspend fun search(
        target: PlayTarget,
        detail: TmdbDetail,
        layout: AnimeSeasonLayout?,
    ): List<NewznabItem> = when (target) {
        is PlayTarget.Movie -> {
            val imdbId = detail.imdbId
                ?: return emptyList()
            fromAll { it.movie(imdbId) }
        }
        is PlayTarget.Episode -> {
            val tvdbId = detail.externalIds?.tvdbId
                ?: return emptyList()
            val [tmdbTarget, release] = resolveEpisodeNumbers(
                show = detail,
                target = target,
                layout = layout,
            )
            val numbers = listOf(tmdbTarget.season to tmdbTarget.episode) + listOfNotNull(release)
            val bySeason = numbers.map { [season, episode] ->
                suspend {
                    fromAll {
                        it.episode(
                            tvdbId = tvdbId,
                            season = season,
                            episode = episode,
                        )
                    }
                }
            }
            val byAbsoluteNumber = if (detail.isAnime && tmdbTarget.season >= 1) {
                listOf(
                    suspend {
                        animeByAbsoluteNumber(
                            show = detail,
                            target = tmdbTarget,
                            release = release,
                        )
                    },
                )
            } else {
                emptyList()
            }
            val rounds = (bySeason + byAbsoluteNumber).runTogether()
            rounds.forEach { round ->
                round.exceptionOrNull()?.let { logger.error { "Episode search failed: ${it.message}" } }
            }
            mergeResults(rounds)
        }
    }

    /**
     * Resolves a presented [target] to its TMDB `(season, episode)` and, when releases number the episode differently,
     * its release `(season, episode)`.
     */
    private suspend fun resolveEpisodeNumbers(
        show: TmdbDetail,
        target: PlayTarget.Episode,
        layout: AnimeSeasonLayout?,
    ): Pair<PlayTarget.Episode, Pair<Int, Int>?> {
        if (layout == null) {
            return target to animeReleaseNumber(
                show = show,
                target = target,
            )
        }

        val mapped = layout.toTmdb(
            EpisodeNumber(
                season = target.season,
                episode = target.episode,
            ),
        )
        val tmdbTarget = target.copy(
            season = mapped.season,
            episode = mapped.episode,
        )
        val release = (target.season to target.episode).takeIf { it != (tmdbTarget.season to tmdbTarget.episode) }
        return tmdbTarget to release
    }

    /**
     * Whether [source] fits [client]'s supported video codecs and bitrate ceiling (using the cached runtime for
     * [target] when known). Used so a resume point from an unrestricted device does not force an incompatible release
     * onto a constrained client.
     */
    suspend fun fitsClient(
        target: PlayTarget,
        source: Source,
        client: ClientCapabilities,
    ): Boolean {
        if (client == ClientCapabilities.NONE) return true
        val attributes = parseReleaseAttributes(tagSection(source.releaseName))
        if (client.isUnsupportedCodec(attributes.codec)) return false

        val bitrate = estimatedBitrateBps(
            sizeBytes = source.sizeBytes,
            runtimeMinutes = searchCache.getIfPresent(target)?.runtimeMinutes,
        )
        return !client.exceedsMaxBitrate(bitrate)
    }

    /**
     * TMDB's ISO 639-1 code for the language [target] was made in, such as "ja", from its last search: every play
     * starts with one. Null when it was never searched.
     */
    fun originalLanguage(target: PlayTarget): String? = originalLanguages.getIfPresent(target)

    fun item(sourceId: String): NewznabItem? = itemsById.getIfPresent(sourceId)

    /** Downloads the NZB through the indexer client that returned [item], preserving its timeout and User-Agent. */
    suspend fun nzb(item: NewznabItem): ByteArray {
        val client = indexers.getOrElse(item.indexerIndex) { indexers.first() }
        return client.nzb(item.link)
    }

    suspend fun markFailed(sourceId: String) = failedReleases.markFailed(sourceId)

    /** Every release known to be dead. */
    suspend fun failedIds(): Set<String> = failedReleases.all()

    /** Runs [search] on one indexer, counting its time and outcome in the stats. */
    private suspend fun searchIndexer(
        index: Int,
        indexer: NewznabClient,
        search: suspend (NewznabClient) -> List<NewznabItem>,
    ): List<NewznabItem> {
        val started = TimeSource.Monotonic.markNow()
        fun record(succeeded: Boolean) = stats?.recordIndexerQuery(
            indexerIndex = index,
            succeeded = succeeded,
            durationMs = started.elapsedNow().inWholeMilliseconds,
        )

        return try {
            search(indexer)
                .map { it.copy(indexerIndex = index) }
                .also { record(succeeded = true) }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            record(succeeded = false)
            throw exception
        }
    }

    /** [search] run on every indexer at once. One that fails is logged and skipped. */
    private suspend fun fromAll(search: suspend (NewznabClient) -> List<NewznabItem>): List<NewznabItem> {
        val results = indexers
            .mapIndexed { index, indexer ->
                suspend {
                    searchIndexer(
                        index = index,
                        indexer = indexer,
                        search = search,
                    )
                }
            }
            .runTogether()
        results.forEachIndexed { index, result ->
            result.exceptionOrNull()?.let { logger.error { "Indexer ${index + 1} failed: ${it.message}" } }
        }
        return mergeResults(results)
    }
}

/** Runs every search at once, each one's failure kept in its result. */
private suspend fun <T> List<suspend () -> T>.runTogether(): List<Result<T>> = coroutineScope {
    map { search ->
        async {
            try {
                Result.success(search())
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Result.failure(exception)
            }
        }
    }.awaitAll()
}
