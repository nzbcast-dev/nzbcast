package nzbcast.server.stats

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.asCache
import io.github.carterhudson.usenet.NntpServer
import io.github.carterhudson.usenet.PoolStats
import io.github.carterhudson.usenet.UsenetClient
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nzbcast.server.Settings
import nzbcast.server.library.BlockUsageStore
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.MyListStore
import nzbcast.server.library.PlayabilityStore
import nzbcast.server.library.ProgressStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.playback.BlockUsageSnapshot
import nzbcast.server.playback.BlockUsageTracker
import nzbcast.server.playback.blockUsageByAccountKey
import nzbcast.server.settings.IndexerStatusCache
import nzbcast.server.settings.ROUTE_SETTINGS
import java.net.URI
import java.net.URISyntaxException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

internal const val ROUTE_STATS = "$ROUTE_SETTINGS/stats"
private const val PRIMARY_POOL_LABEL = "Primary"
private const val PRIMARY_POOL_INDEX = 0
private val LIBRARY_STATS_TTL = 30.seconds.toJavaDuration()

/**
 * Exposes live server telemetry as JSON at `GET /settings/stats` and builds the initial snapshot rendered into the
 * `/settings#stats` card.
 */
class StatsRoutes(
    private val settings: Settings,
    private val collector: StatsCollector,
    private val usenet: UsenetClient? = null,
    private val blockUsageTracker: BlockUsageTracker? = null,
    private val blockUsageStore: BlockUsageStore? = null,
    private val indexerStatusCache: IndexerStatusCache? = null,
    private val failedReleases: FailedReleaseStore? = null,
    private val unavailable: UnavailableStore? = null,
    private val playability: PlayabilityStore? = null,
    private val releaseGroups: SeriesReleaseGroupStore? = null,
    private val trackSelections: SeriesTrackSelectionStore? = null,
    private val myList: MyListStore? = null,
    private val progress: ProgressStore? = null,
) {
    // Counting reads whole tables, so open pages polling every two seconds share one count.
    private val libraryStats = Caffeine.newBuilder()
        .expireAfterWrite(LIBRARY_STATS_TTL)
        .asCache<Unit, LibraryStats>()

    fun mount(route: Route) = with(route) {
        get(ROUTE_STATS) {
            call.respond(snapshot())
        }
    }

    /** Builds a fresh [ServerStatsSnapshot] without triggering outbound network probes. */
    suspend fun snapshot(): ServerStatsSnapshot {
        val activity = collector.readActivity()
        return collector.snapshot(
            usenetPools = buildUsenetPools(activity),
            configuredIndexers = configuredIndexers(),
            library = libraryStats.get(Unit) { buildLibraryStats() },
            activity = activity.history,
        )
    }

    private suspend fun buildUsenetPools(activity: ActivitySnapshot): List<UsenetPoolStats> {
        val rawPools = withContext(Dispatchers.IO) { usenet?.poolStats().orEmpty() }
        val usageByKey = blockUsageByAccountKey(
            tracker = blockUsageTracker,
            store = blockUsageStore,
        ).orEmpty()

        val pools = mutableListOf<UsenetPoolStats>()
        if (settings.usenet.host.isNotBlank()) {
            pools += usenetPoolStats(
                label = PRIMARY_POOL_LABEL,
                server = settings.usenet,
                poolStats = rawPools.getOrNull(PRIMARY_POOL_INDEX),
                history = activity.poolHistory(PRIMARY_POOL_INDEX),
            )
        }

        // UsenetClient lists fallback block pools immediately after the primary pool.
        settings.usenetBlocks.forEachIndexed { index, block ->
            val poolIndex = index + 1
            val saved = usageByKey[block.accountKey]
            val usage = BlockUsageSnapshot(
                articles = saved?.articles ?: 0L,
                bytes = saved?.bytes ?: 0L,
                quotaGb = block.quotaGb,
            )
            pools += usenetPoolStats(
                label = "Block ${block.slot}",
                server = block.server,
                poolStats = rawPools.getOrNull(poolIndex),
                history = activity.poolHistory(poolIndex),
                savedUsage = usage,
            )
        }

        return pools
    }

    private fun usenetPoolStats(
        label: String,
        server: NntpServer,
        poolStats: PoolStats?,
        history: List<Long>,
        savedUsage: BlockUsageSnapshot? = null,
    ): UsenetPoolStats = UsenetPoolStats(
        label = label,
        host = server.host,
        openConnections = poolStats?.openConnections ?: 0,
        activeConnections = poolStats?.activeConnections ?: 0,
        maxConnections = poolStats?.maxConnections ?: server.connections,
        articles = savedUsage?.articles ?: poolStats?.articles ?: 0L,
        bytes = savedUsage?.bytes ?: poolStats?.bytes ?: 0L,
        articlesSinceStart = poolStats?.articles ?: 0L,
        bytesSinceStart = poolStats?.bytes ?: 0L,
        bytesPerSecond = history.lastOrNull() ?: 0L,
        bytesPerSecondHistory = history,
        quotaGb = savedUsage?.quotaGb,
        quotaReached = savedUsage?.quotaReached ?: false,
    )

    private fun configuredIndexers(): List<ConfiguredIndexer> = settings.indexers.map { indexer ->
        val cached = indexerStatusCache?.cachedStatus(
            url = indexer.url,
            apiKey = indexer.apiKey,
            queryUserAgent = settings.userAgents.indexerQueryFor(indexer.queryUserAgent),
        )
        ConfiguredIndexer(
            slot = indexer.slot,
            name = indexer.name ?: hostOf(indexer.url) ?: "Indexer ${indexer.slot}",
            status = cached?.status,
            statusCheckedAtEpochMs = cached?.checkedAtEpochMs,
        )
    }

    private suspend fun buildLibraryStats(): LibraryStats = LibraryStats(
        failedReleases = failedReleases?.count() ?: 0L,
        unavailableTitles = unavailable?.count() ?: 0L,
        hiddenTitles = playability?.countHidden() ?: 0L,
        releaseGroupLocks = releaseGroups?.listAll()?.size?.toLong() ?: 0L,
        trackSelections = trackSelections?.listAll()?.size?.toLong() ?: 0L,
        myListCount = myList?.count() ?: 0L,
        continueWatchingCount = progress?.continueWatching()?.size?.toLong() ?: 0L,
    )
}

/** A connection being handed back counts as both in use and idle for a moment, so the sum is capped at the limit. */
internal val PoolStats.openConnections: Int
    get() = (activeConnections + idleConnections).coerceAtMost(maxConnections)

/** Only the host, since the rest of an indexer's address can hold its key. */
private fun hostOf(url: String): String? = try {
    URI(url).host
} catch (_: URISyntaxException) {
    null
}
