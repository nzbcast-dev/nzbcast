package nzbcast.server.playback

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nzbcast.server.UsenetBlock
import nzbcast.server.library.BlockUsageStore
import nzbcast.server.library.BlockUsageTotals
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

private val logger = KotlinLogging.logger {}

/**
 * Tracks live and persisted per-block-account usage (articles and bytes), enforces optional GB quota caps,
 * flushes deltas to [store], and supports live counter resets without restarting the server.
 */
class BlockUsageTracker(
    private val blocks: List<UsenetBlock>,
    private val store: BlockUsageStore,
    liveArticles: () -> List<Long> = { emptyList() },
    liveBytes: () -> List<Long> = { emptyList() },
    private val flushInterval: Duration = 1.minutes,
) {
    @Volatile
    private var liveArticlesSource: () -> List<Long> = liveArticles

    @Volatile
    private var liveBytesSource: () -> List<Long> = liveBytes

    private val mutex = Mutex()
    private val initialTotals: Map<String, BlockUsageTotals> = store.loadAllBlocking()
    private val persistedArticles = blocks.map { block ->
        AtomicLong(initialTotals[block.accountKey]?.articles ?: 0L)
    }
    private val persistedBytes = blocks.map { block ->
        AtomicLong(initialTotals[block.accountKey]?.bytes ?: 0L)
    }
    private val flushedArticles = List(blocks.size) { AtomicLong(0L) }
    private val flushedBytes = List(blocks.size) { AtomicLong(0L) }
    private val quotaWarned = blocks.mapIndexed { index, block ->
        val quota = block.quotaBytes
        AtomicBoolean(quota != null && persistedBytes[index].get() >= quota)
    }

    /** Attaches direct live-counter callbacks once the UsenetClient instance is constructed. */
    fun attachLiveSource(
        liveArticles: () -> List<Long>,
        liveBytes: () -> List<Long>,
    ) {
        liveArticlesSource = liveArticles
        liveBytesSource = liveBytes
    }

    /**
     * Returns whether fallback [fallbackIndex] is still under its configured GB quota cap.
     * Safe to call concurrently from UsenetClient download and health-check coroutines; concurrent in-flight
     * downloads may briefly overshoot the cap by the active read-ahead window.
     */
    fun isFallbackAllowed(fallbackIndex: Int): Boolean {
        val block = blocks.getOrNull(fallbackIndex) ?: return true
        val quotaBytes = block.quotaBytes ?: return true

        val currentBytes = persistedBytes[fallbackIndex].get() + unflushedDelta(
            live = liveBytesSource(),
            index = fallbackIndex,
            flushed = flushedBytes,
        )
        if (currentBytes < quotaBytes) return true

        maybeWarnQuotaReached(
            index = fallbackIndex,
            currentBytes = currentBytes,
        )
        return false
    }

    /** Flushes any newly downloaded fallback articles and bytes to SQLite and logs a per-minute summary. */
    suspend fun flush() = withContext(NonCancellable) {
        mutex.withLock {
            val nowArticles = liveArticlesSource()
            val nowBytes = liveBytesSource()
            val addedArticles = MutableList(blocks.size) { 0L }
            val addedBytes = MutableList(blocks.size) { 0L }

            for (index in blocks.indices) {
                val delta = unflushedUsage(
                    index = index,
                    liveArticles = nowArticles,
                    liveBytes = nowBytes,
                )
                if (delta.isEmpty) continue

                flushBlock(
                    index = index,
                    delta = delta,
                )
                addedArticles[index] = delta.articles
                addedBytes[index] = delta.bytes
            }

            logAddedUsage(
                addedArticles = addedArticles,
                addedBytes = addedBytes,
            )
        }
    }

    /** Periodically flushes usage deltas to SQLite, surviving transient errors and flushing on shutdown. */
    suspend fun runFlushLoop() {
        try {
            while (true) {
                delay(flushInterval)
                flushOrLog("Failed to flush block usage to library database")
            }
        } finally {
            flushOrLog("Failed final block usage flush on shutdown")
        }
    }

    /** Resets persisted and in-memory usage for [accountKey], immediately re-enabling a capped block. */
    suspend fun reset(accountKey: String) = withContext(NonCancellable) {
        mutex.withLock {
            store.reset(accountKey)

            val nowArticles = liveArticlesSource()
            val nowBytes = liveBytesSource()

            for (index in blocks.indices) {
                if (blocks[index].accountKey != accountKey) continue

                flushedArticles[index].set(nowArticles.getOrElse(index) { 0L })
                flushedBytes[index].set(nowBytes.getOrElse(index) { 0L })
                persistedArticles[index].set(0L)
                persistedBytes[index].set(0L)
                quotaWarned[index].set(false)
            }
        }
    }

    /**
     * Returns live usage totals for all known accounts, combining SQLite rows (including disabled blocks)
     * with unflushed in-memory deltas for active blocks.
     */
    suspend fun usageByAccountKey(): Map<String, BlockUsageSnapshot> {
        val result = store.all()
            .mapValues { [_, totals] -> totals.toSnapshot() }
            .toMutableMap()

        val nowArticles = liveArticlesSource()
        val nowBytes = liveBytesSource()

        for (index in blocks.indices) {
            val block = blocks[index]
            (val articles, val bytes) = unflushedUsage(
                index = index,
                liveArticles = nowArticles,
                liveBytes = nowBytes,
            )
            result[block.accountKey] = BlockUsageSnapshot(
                articles = persistedArticles[index].get() + articles,
                bytes = persistedBytes[index].get() + bytes,
                quotaGb = block.quotaGb,
            )
        }

        return result
    }

    private suspend fun flushBlock(
        index: Int,
        delta: UsageDelta,
    ) {
        val block = blocks[index]

        store.add(
            accountKey = block.accountKey,
            host = block.server.host,
            articlesDelta = delta.articles,
            bytesDelta = delta.bytes,
        )

        flushedArticles[index].addAndGet(delta.articles)
        flushedBytes[index].addAndGet(delta.bytes)
        persistedArticles[index].addAndGet(delta.articles)
        persistedBytes[index].addAndGet(delta.bytes)

        val quotaBytes = block.quotaBytes ?: return
        val totalBytes = persistedBytes[index].get()
        if (totalBytes >= quotaBytes) {
            maybeWarnQuotaReached(
                index = index,
                currentBytes = totalBytes,
            )
        }
    }

    private fun logAddedUsage(
        addedArticles: List<Long>,
        addedBytes: List<Long>,
    ) {
        if (addedArticles.sum() <= 0L) return

        logger.info {
            blockUsageLine(
                blocks = blocks.map { it.server },
                addedArticles = addedArticles,
                addedBytes = addedBytes,
            )
        }
    }

    private suspend fun flushOrLog(failureMessage: String) {
        try {
            flush()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            logger.warn(exception) { failureMessage }
        }
    }

    private fun unflushedUsage(
        index: Int,
        liveArticles: List<Long>,
        liveBytes: List<Long>,
    ): UsageDelta = UsageDelta(
        articles = unflushedDelta(
            live = liveArticles,
            index = index,
            flushed = flushedArticles,
        ),
        bytes = unflushedDelta(
            live = liveBytes,
            index = index,
            flushed = flushedBytes,
        ),
    )

    private fun unflushedDelta(
        live: List<Long>,
        index: Int,
        flushed: List<AtomicLong>,
    ): Long = (live.getOrElse(index) { 0L } - flushed[index].get()).coerceAtLeast(0L)

    private fun maybeWarnQuotaReached(
        index: Int,
        currentBytes: Long,
    ) {
        if (!quotaWarned[index].compareAndSet(false, true)) return

        (val server, val quotaGb) = blocks[index]
        logger.warn {
            "Block account ${server.host} reached its $quotaGb GB quota cap " +
                "(${formatBlockBytes(currentBytes)}) and will be skipped until reset."
        }
    }

    private data class UsageDelta(
        val articles: Long,
        val bytes: Long,
    ) {
        val isEmpty: Boolean
            get() = articles <= 0L && bytes <= 0L
    }
}
