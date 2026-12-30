package nzbcast.server.catalog

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.asCache
import com.sksamuel.aedile.core.expireAfterWrite
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import nzbcast.server.EpisodeNumber
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.catalog.tmdb.TmdbDetail
import nzbcast.server.catalog.tmdb.releaseOrdering
import nzbcast.server.instantTicker
import nzbcast.server.logs.redactedMessage
import nzbcast.shared.playback.PlayTarget
import java.time.Instant
import kotlin.time.Duration.Companion.hours

private val logger = KotlinLogging.logger {}
private val LAYOUT_CACHE_TTL = 6.hours
private const val MAX_LAYOUT_CACHE_ENTRIES = 512L

/**
 * Resolves and caches seasonal layouts for anime shows from TMDB episode groups when [enabled] is true.
 * Serves the last known layout if a refresh fails; returns [LayoutLookup.Failed] only on a first lookup failure so
 * callers never silently write presented numbers into TMDB storage.
 */
class AnimeSeasonResolver(
    private val tmdb: TmdbClient,
    private val enabled: Boolean,
    clock: () -> Instant = Instant::now,
) {
    private class CachedLayout(val layout: AnimeSeasonLayout?)

    /** Stacktrace-less wrapper so Caffeine does not log noisy stack traces on transient TMDB errors. */
    private class LookupFailedException(val reason: String) : Exception(null, null, false, false)

    private val freshCache = Caffeine.newBuilder()
        .maximumSize(MAX_LAYOUT_CACHE_ENTRIES)
        .expireAfterWrite(LAYOUT_CACHE_TTL)
        .ticker(instantTicker(clock))
        .asCache<Int, CachedLayout>()

    private val lastKnown = Caffeine.newBuilder()
        .maximumSize(MAX_LAYOUT_CACHE_ENTRIES)
        .build<Int, CachedLayout>()

    suspend fun lookup(show: TmdbDetail): LayoutLookup {
        if (!enabled || !show.isAnime) return LayoutLookup.Ready(layout = null)
        return loadCached(showId = show.id) { show }
    }

    suspend fun lookup(showId: Int): LayoutLookup {
        if (!enabled) return LayoutLookup.Ready(layout = null)
        freshCache.getIfPresent(showId)?.let { return LayoutLookup.Ready(layout = it.layout) }
        return loadCached(showId = showId) { tmdb.show(showId) }
    }

    /**
     * Translates a presented [PlayTarget] back to TMDB's `(season, episode)` numbering, or returns null if the
     * seasonal layout lookup failed with no cached layout available.
     */
    suspend fun toTmdbOrNull(target: PlayTarget): PlayTarget? {
        if (!enabled) return target
        val episode = target as? PlayTarget.Episode ?: return target
        if (episode.season < 1) return episode

        return when (val result = lookup(episode.tmdbId)) {
            is LayoutLookup.Failed -> null
            is LayoutLookup.Ready -> {
                val layout = result.layout ?: return episode
                val mapped = layout.toTmdb(
                    EpisodeNumber(
                        season = episode.season,
                        episode = episode.episode,
                    ),
                )
                episode.copy(
                    season = mapped.season,
                    episode = mapped.episode,
                )
            }
        }
    }

    private suspend fun loadCached(
        showId: Int,
        loadDetail: suspend () -> TmdbDetail,
    ): LayoutLookup = try {
        val loaded = freshCache.get(showId) {
            try {
                val layout = loadLayout(loadDetail())
                CachedLayout(layout = layout).also { lastKnown.put(showId, it) }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                throw LookupFailedException(exception.redactedMessage())
            }
        }
        LayoutLookup.Ready(layout = loaded.layout)
    } catch (exception: LookupFailedException) {
        fallbackToLastKnown(
            showId = showId,
            reason = exception.reason,
        )
    }

    private suspend fun loadLayout(show: TmdbDetail): AnimeSeasonLayout? {
        if (!show.isAnime) return null
        val ordering = tmdb.episodeGroups(show.id).results.releaseOrdering() ?: return null

        return AnimeSeasonLayout.from(
            detail = show,
            group = tmdb.episodeGroup(ordering.id),
        )
    }

    private fun fallbackToLastKnown(
        showId: Int,
        reason: String,
    ): LayoutLookup {
        val stale = lastKnown.getIfPresent(showId)
        if (stale != null) {
            logger.warn {
                "Seasonal anime layout refresh failed for show $showId ($reason); serving cached layout"
            }
            return LayoutLookup.Ready(layout = stale.layout)
        }

        logger.warn { "Seasonal anime layout lookup failed for show $showId: $reason" }
        return LayoutLookup.Failed(reason = reason)
    }
}

/** [target] in TMDB's numbering; unchanged without a resolver, null when the layout could not be loaded. */
internal suspend fun AnimeSeasonResolver?.tmdbTargetOrNull(target: PlayTarget): PlayTarget? =
    if (this == null) target else toTmdbOrNull(target)
