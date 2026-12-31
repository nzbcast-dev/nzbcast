package nzbcast.server.stats

import kotlinx.coroutines.delay
import nzbcast.server.sources.IndexerStatus
import nzbcast.shared.playback.PlayTarget
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal const val ACTIVITY_SAMPLE_INTERVAL_SECONDS = 1
internal const val ACTIVITY_HISTORY_POINTS = 120

private const val MAX_LISTED_STREAMS = 10

// More than are listed, so a stream paused for hours is still counted when it resumes.
private const val MAX_KEPT_STREAMS = 100
private const val SPEED_WINDOW_SECONDS = 5

// One more than the window, for the second still being filled.
private const val SPEED_BUCKETS = SPEED_WINDOW_SECONDS + 1
private const val ACTIVE_STREAM_WINDOW_MS = 15_000L
private const val MILLIS_PER_SECOND = 1_000L

/**
 * Thread-safe in-memory collector for live playback, stream throughput, rolling network activity, and indexer search
 * metrics.
 */
class StatsCollector(
    private val startedAt: Instant = Instant.now(),
    private val clock: () -> Instant = Instant::now,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val releasesOpened = AtomicLong(0L)
    private val playsFailed = AtomicLong(0L)
    private val deadReleasesSkipped = AtomicLong(0L)
    private val totalOpenDurationMs = AtomicLong(0L)
    private val totalStreamBytes = AtomicLong(0L)

    private val searchRequests = AtomicLong(0L)
    private val searchCacheHits = AtomicLong(0L)

    private val streams = ConcurrentHashMap<String, StreamRecord>()
    private val probingStreams = ConcurrentHashMap.newKeySet<String>()
    private val indexers = ConcurrentHashMap<Int, IndexerRecord>()

    private val activityLock = Any()
    private var lastSampleMark: TimeMark? = null
    private var lastPoolBytes: List<Long> = emptyList()
    private var lastStreamBytes: Long = 0L
    private val activitySamples = ArrayDeque<ActivitySample>(ACTIVITY_HISTORY_POINTS)

    fun recordPlayStarted(
        streamId: String,
        target: PlayTarget,
        releaseName: String,
        sizeBytes: Long,
        openDurationMs: Long,
        deadSkipped: Int,
    ) {
        val nowMs = clock().toEpochMilli()
        releasesOpened.incrementAndGet()
        totalOpenDurationMs.addAndGet(openDurationMs.coerceAtLeast(0L))
        deadReleasesSkipped.addAndGet(deadSkipped.toLong())

        streams[streamId] = StreamRecord(
            streamId = streamId,
            targetLabel = formatTargetLabel(target),
            releaseName = releaseName,
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            startedAtEpochMs = nowMs,
        )
        trimOldStreams(nowMs)
    }

    fun recordPlayFailed(deadSkipped: Int) {
        playsFailed.incrementAndGet()
        deadReleasesSkipped.addAndGet(deadSkipped.toLong())
    }

    /** Marks [streamId] as being probed internally by ffprobe so probe reads are excluded from viewer stream stats. */
    fun beginProbe(streamId: String) {
        probingStreams += streamId
    }

    /** Clears the internal probe mark for [streamId] once ffprobe finishes. */
    fun endProbe(streamId: String) {
        probingStreams -= streamId
    }

    fun recordStreamBytes(
        streamId: String,
        bytes: Int,
    ) {
        if (bytes <= 0 || streamId in probingStreams) return

        val record = streams[streamId] ?: return
        val byteCount = bytes.toLong()
        totalStreamBytes.addAndGet(byteCount)
        record.addBytes(
            bytes = byteCount,
            nowMs = clock().toEpochMilli(),
        )
    }

    fun recordSearch(cacheHit: Boolean) {
        searchRequests.incrementAndGet()
        if (cacheHit) searchCacheHits.incrementAndGet()
    }

    /** Counts a query to the enabled indexer at [indexerIndex], in the order [snapshot] is given them. */
    fun recordIndexerQuery(
        indexerIndex: Int,
        succeeded: Boolean,
        durationMs: Long,
    ) {
        val indexer = indexers.computeIfAbsent(indexerIndex) { IndexerRecord() }
        indexer.addQuery(
            succeeded = succeeded,
            durationMs = durationMs.coerceAtLeast(0L),
            nowMs = clock().toEpochMilli(),
        )
    }

    /**
     * Records one rolling-window sample from cumulative per-pool Usenet download byte totals and cumulative viewer
     * stream bytes over the same monotonic interval. The first call establishes the byte baseline.
     */
    fun recordActivitySample(usenetPoolBytes: List<Long>) {
        val currentStreamBytes = totalStreamBytes.get()

        synchronized(activityLock) {
            val previousMark = lastSampleMark
            if (previousMark == null) {
                lastSampleMark = timeSource.markNow()
                lastPoolBytes = usenetPoolBytes.toList()
                lastStreamBytes = currentStreamBytes
                return
            }

            val elapsedMs = previousMark.elapsedNow().inWholeMilliseconds
            if (elapsedMs <= 0L) return

            fillMissedSamples(
                elapsedMs = elapsedMs,
                poolCount = usenetPoolBytes.size,
            )

            val poolRates = usenetPoolBytes.mapIndexed { index, currentBytes ->
                val previousBytes = lastPoolBytes.getOrElse(index) { 0L }
                bytesPerSecond(
                    deltaBytes = (currentBytes - previousBytes).coerceAtLeast(0L),
                    elapsedMs = elapsedMs,
                )
            }
            val streamRate = bytesPerSecond(
                deltaBytes = (currentStreamBytes - lastStreamBytes).coerceAtLeast(0L),
                elapsedMs = elapsedMs,
            )

            appendActivitySample(
                ActivitySample(
                    usenetBytesPerSecond = poolRates.sum(),
                    streamBytesPerSecond = streamRate,
                    poolBytesPerSecond = poolRates,
                ),
            )
            lastSampleMark = timeSource.markNow()
            lastPoolBytes = usenetPoolBytes.toList()
            lastStreamBytes = currentStreamBytes
        }
    }

    /** Periodically samples Usenet and stream throughput into the rolling activity history until cancelled. */
    suspend fun runSamplingLoop(
        usenetPoolBytes: () -> List<Long>,
        interval: Duration = ACTIVITY_SAMPLE_INTERVAL_SECONDS.seconds,
    ) {
        recordActivitySample(usenetPoolBytes())
        while (true) {
            delay(interval)
            recordActivitySample(usenetPoolBytes())
        }
    }

    /** Returns an atomic readout of the rolling activity history and per-pool throughput histories. */
    internal fun readActivity(): ActivitySnapshot = synchronized(activityLock) {
        val samples = activitySamples.toList()
        val paddingCount = (ACTIVITY_HISTORY_POINTS - samples.size).coerceAtLeast(0)
        val leadingZeros = List(paddingCount) { 0L }
        val poolCount = samples.maxOfOrNull { it.poolBytesPerSecond.size } ?: 0

        val history = ActivityHistory(
            intervalSeconds = ACTIVITY_SAMPLE_INTERVAL_SECONDS,
            usenetBytesPerSecond = leadingZeros + samples.map { it.usenetBytesPerSecond },
            streamBytesPerSecond = leadingZeros + samples.map { it.streamBytesPerSecond },
        )
        val poolHistories = List(poolCount) { poolIndex ->
            leadingZeros + samples.map { it.poolBytesPerSecond.getOrElse(poolIndex) { 0L } }
        }

        ActivitySnapshot(
            history = history,
            poolHistories = poolHistories,
        )
    }

    fun snapshot(
        usenetPools: List<UsenetPoolStats>,
        configuredIndexers: List<ConfiguredIndexer>,
        library: LibraryStats,
        activity: ActivityHistory = readActivity().history,
    ): ServerStatsSnapshot {
        val nowMs = clock().toEpochMilli()
        val uptimeSeconds = ((nowMs - startedAt.toEpochMilli()) / MILLIS_PER_SECOND).coerceAtLeast(0L)
        val jvm = Runtime.getRuntime()
        val heapUsed = (jvm.totalMemory() - jvm.freeMemory()).coerceAtLeast(0L)
        val heapMax = jvm.maxMemory().coerceAtLeast(0L)

        val streamSnapshots = streams.values
            .map { it.toStats(nowMs) }
            .sortedWith(
                compareByDescending<StreamStats> { it.active }
                    .thenByDescending { it.lastActivityEpochMs }
                    .thenByDescending { it.startedAtEpochMs },
            )

        val activeStreamCount = streamSnapshots.count { it.active }
        val aggregateBytesPerSecond = streamSnapshots.filter { it.active }.sumOf { it.bytesPerSecond }

        val opened = releasesOpened.get()
        val averageOpenMs = if (opened > 0L) totalOpenDurationMs.get() / opened else 0L

        return ServerStatsSnapshot(
            runtime = ServerRuntimeStats(
                uptimeSeconds = uptimeSeconds,
                heapUsedBytes = heapUsed,
                heapMaxBytes = heapMax,
                activeStreamCount = activeStreamCount,
                aggregateBytesPerSecond = aggregateBytesPerSecond,
            ),
            activity = activity,
            playback = PlaybackStats(
                openedCount = opened,
                failedCount = playsFailed.get(),
                deadReleasesSkipped = deadReleasesSkipped.get(),
                averageOpenMs = averageOpenMs,
                recentStreams = streamSnapshots.take(MAX_LISTED_STREAMS),
            ),
            usenetPools = usenetPools,
            search = SearchStats(
                totalRequests = searchRequests.get(),
                cacheHits = searchCacheHits.get(),
                indexers = buildIndexerStats(configuredIndexers),
            ),
            library = library,
        )
    }

    private fun fillMissedSamples(
        elapsedMs: Long,
        poolCount: Int,
    ) {
        val intervalMs = ACTIVITY_SAMPLE_INTERVAL_SECONDS * MILLIS_PER_SECOND
        if (elapsedMs < intervalMs * 2L) return

        val windowMs = ACTIVITY_HISTORY_POINTS * intervalMs
        if (elapsedMs >= windowMs) {
            activitySamples.clear()
            return
        }

        val missedSlots = ((elapsedMs / intervalMs) - 1L)
            .toInt()
            .coerceAtMost(ACTIVITY_HISTORY_POINTS - 1)
        val emptyPools = List(poolCount) { 0L }
        repeat(missedSlots) {
            appendActivitySample(
                ActivitySample(
                    usenetBytesPerSecond = 0L,
                    streamBytesPerSecond = 0L,
                    poolBytesPerSecond = emptyPools,
                ),
            )
        }
    }

    private fun appendActivitySample(sample: ActivitySample) {
        if (activitySamples.size >= ACTIVITY_HISTORY_POINTS) {
            activitySamples.removeFirst()
        }
        activitySamples.addLast(sample)
    }

    private fun bytesPerSecond(
        deltaBytes: Long,
        elapsedMs: Long,
    ): Long = ((deltaBytes.toDouble() * MILLIS_PER_SECOND) / elapsedMs).toLong()

    private fun buildIndexerStats(configuredIndexers: List<ConfiguredIndexer>): List<IndexerStats> =
        configuredIndexers.mapIndexed { index, configured ->
            val record = indexers[index]
            val queries = record?.queries?.get() ?: 0L
            val totalLatencyMs = record?.totalLatencyMs?.get() ?: 0L
            val lastQuery = record?.lastQuery
            val preferQuery = configured.status != null &&
                lastQuery != null &&
                configured.statusCheckedAtEpochMs != null &&
                lastQuery.atEpochMs > configured.statusCheckedAtEpochMs

            val resolvedHealth = when {
                preferQuery -> lastQuery.health
                configured.status is IndexerStatus.Working -> IndexerHealth.WORKING
                configured.status is IndexerStatus.Failed -> IndexerHealth.FAILED
                lastQuery != null -> lastQuery.health
                else -> IndexerHealth.UNCHECKED
            }
            val failureReason = if (!preferQuery && resolvedHealth == IndexerHealth.FAILED) {
                (configured.status as? IndexerStatus.Failed)?.reason
            } else {
                null
            }

            IndexerStats(
                slot = configured.slot,
                name = configured.name,
                queries = queries,
                failures = record?.failures?.get() ?: 0L,
                averageLatencyMs = if (queries > 0L) totalLatencyMs / queries else 0L,
                health = resolvedHealth,
                failureReason = failureReason,
            )
        }

    private fun trimOldStreams(nowMs: Long) {
        if (streams.size <= MAX_KEPT_STREAMS) return

        val removable = streams.values
            .filter { nowMs - it.lastActivityEpochMs.get() > ACTIVE_STREAM_WINDOW_MS }
            .sortedBy { it.lastActivityEpochMs.get() }
        var excess = streams.size - MAX_KEPT_STREAMS
        for (candidate in removable) {
            if (excess <= 0) break
            if (streams.remove(candidate.streamId, candidate)) excess--
        }
    }

    private class ActivitySample(
        val usenetBytesPerSecond: Long,
        val streamBytesPerSecond: Long,
        val poolBytesPerSecond: List<Long>,
    )

    private class QueryOutcome(
        val succeeded: Boolean,
        val atEpochMs: Long,
    ) {
        val health: IndexerHealth
            get() = if (succeeded) IndexerHealth.WORKING else IndexerHealth.FAILED
    }

    private class IndexerRecord {
        val queries = AtomicLong(0L)
        val failures = AtomicLong(0L)
        val totalLatencyMs = AtomicLong(0L)

        @Volatile
        var lastQuery: QueryOutcome? = null
            private set

        fun addQuery(
            succeeded: Boolean,
            durationMs: Long,
            nowMs: Long,
        ) {
            queries.incrementAndGet()
            if (!succeeded) failures.incrementAndGet()
            totalLatencyMs.addAndGet(durationMs)
            lastQuery = QueryOutcome(
                succeeded = succeeded,
                atEpochMs = nowMs,
            )
        }
    }

    private class StreamRecord(
        val streamId: String,
        val targetLabel: String,
        val releaseName: String,
        val sizeBytes: Long,
        val startedAtEpochMs: Long,
    ) {
        val bytesServed = AtomicLong(0L)
        val lastActivityEpochMs = AtomicLong(startedAtEpochMs)
        private val bucketSeconds = LongArray(SPEED_BUCKETS) { Long.MIN_VALUE }
        private val bucketBytes = LongArray(SPEED_BUCKETS)

        fun addBytes(
            bytes: Long,
            nowMs: Long,
        ) {
            bytesServed.addAndGet(bytes)
            lastActivityEpochMs.accumulateAndGet(nowMs, ::maxOf)
            val second = nowMs / MILLIS_PER_SECOND
            val bucket = Math.floorMod(second, SPEED_BUCKETS)
            synchronized(bucketBytes) {
                if (bucketSeconds[bucket] == second) {
                    bucketBytes[bucket] += bytes
                } else {
                    bucketSeconds[bucket] = second
                    bucketBytes[bucket] = bytes
                }
            }
        }

        fun toStats(nowMs: Long): StreamStats {
            val lastActivity = lastActivityEpochMs.get()
            val served = bytesServed.get()
            // A release opened but turned down by the app never sends a byte, so it was never active.
            val active = served > 0L && nowMs - lastActivity <= ACTIVE_STREAM_WINDOW_MS

            return StreamStats(
                targetLabel = targetLabel,
                releaseName = releaseName,
                sizeBytes = sizeBytes,
                bytesServed = served,
                bytesPerSecond = if (active) currentBytesPerSecond(nowMs) else 0L,
                startedAtEpochMs = startedAtEpochMs,
                lastActivityEpochMs = lastActivity,
                active = active,
            )
        }

        /** The average over the last whole seconds; the one in progress would read low. */
        private fun currentBytesPerSecond(nowMs: Long): Long {
            val nowSecond = nowMs / MILLIS_PER_SECOND
            val window = nowSecond - SPEED_WINDOW_SECONDS until nowSecond
            val sum = synchronized(bucketBytes) {
                bucketSeconds.indices
                    .filter { bucketSeconds[it] in window }
                    .sumOf { bucketBytes[it] }
            }
            val elapsedSeconds = (nowSecond - startedAtEpochMs / MILLIS_PER_SECOND)
                .coerceIn(1L, SPEED_WINDOW_SECONDS.toLong())

            return sum / elapsedSeconds
        }
    }
}

private fun formatTargetLabel(target: PlayTarget): String = when (target) {
    is PlayTarget.Movie -> "Movie #${target.tmdbId}"
    is PlayTarget.Episode -> String.format(
        Locale.ROOT,
        "Show #%d S%02dE%02d",
        target.tmdbId,
        target.season,
        target.episode,
    )
}
