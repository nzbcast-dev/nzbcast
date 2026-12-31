package nzbcast.server.stats

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import nzbcast.server.sources.IndexerStatus
import nzbcast.shared.playback.PlayTarget
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class StatsCollectorTest {
    private var now = Instant.ofEpochSecond(1_000L)
    private val timeSource = TestTimeSource()
    private val collector = StatsCollector(
        startedAt = now,
        clock = { now },
        timeSource = timeSource,
    )

    private fun start(streamId: String) = collector.recordPlayStarted(
        streamId = streamId,
        target = PlayTarget.Episode(
            tmdbId = 7,
            season = 1,
            episode = 2,
        ),
        releaseName = streamId,
        sizeBytes = 10_000L,
        openDurationMs = 400L,
        deadSkipped = 2,
    )

    private fun sendBytes(streamId: String) = collector.recordStreamBytes(
        streamId = streamId,
        bytes = 1_000,
    )

    @Test
    fun `speed averages the last five seconds and drops to zero once the stream goes idle`() {
        start("a")
        repeat(10) {
            now = now.plusSeconds(1L)
            sendBytes("a")
        }

        val playing = collector.playbackStats().recentStreams.single()
        assertTrue(playing.active)
        assertEquals(
            expected = 10_000L,
            actual = playing.bytesServed,
        )
        assertEquals(
            expected = 1_000L,
            actual = playing.bytesPerSecond,
        )

        now = now.plusMillis(900L)
        assertEquals(
            expected = 1_000L,
            actual = collector.playbackStats().recentStreams.single().bytesPerSecond,
        )

        now = now.plusSeconds(16L)
        val idle = collector.playbackStats().recentStreams.single()
        assertFalse(idle.active)
        assertEquals(
            expected = 0L,
            actual = idle.bytesPerSecond,
        )
    }

    @Test
    fun `bytes for an unknown stream are ignored`() {
        sendBytes("missing")

        assertTrue(collector.playbackStats().recentStreams.isEmpty())
    }

    @Test
    fun `only the ten most recent streams are listed`() {
        repeat(12) { index ->
            start("stream-$index")
            now = now.plusSeconds(20L)
        }

        assertEquals(
            expected = (11 downTo 2).map { "stream-$it" },
            actual = collector.playbackStats().recentStreams.map { it.releaseName },
        )
    }

    @Test
    fun `a release that never sent a byte is not active`() {
        start("a")

        assertFalse(collector.playbackStats().recentStreams.single().active)
    }

    @Test
    fun `a long-paused stream shows up again when it resumes`() {
        start("paused")
        repeat(20) { index ->
            now = now.plusSeconds(60L)
            start("stream-$index")
        }

        now = now.plusSeconds(60L)
        sendBytes("paused")

        val latest = collector.playbackStats().recentStreams.first()
        assertEquals(
            expected = "paused",
            actual = latest.releaseName,
        )
        assertTrue(latest.active)
    }

    @Test
    fun `every active stream is counted even when only ten are listed`() {
        repeat(12) { index ->
            start("stream-$index")
            sendBytes("stream-$index")
        }

        val snapshot = collector.testSnapshot()
        assertEquals(
            expected = 12,
            actual = snapshot.runtime.activeStreamCount,
        )
        assertEquals(
            expected = 10,
            actual = snapshot.playback.recentStreams.size,
        )
    }

    @Test
    fun `dead releases are counted for plays that start and plays that fail`() {
        start("a")
        collector.recordPlayFailed(deadSkipped = 3)

        val playback = collector.playbackStats()
        assertEquals(
            expected = 5L,
            actual = playback.deadReleasesSkipped,
        )
        assertEquals(
            expected = 400L,
            actual = playback.averageOpenMs,
        )
    }

    @Test
    fun `activity history pads leading zeros, computes matching stream and pool deltas, and rolls over`() {
        start("stream-1")
        collector.recordActivitySample(listOf(10_000L, 0L))

        now = now.plusSeconds(1L)
        timeSource += 1.seconds
        sendBytes("stream-1")
        now = now.plusSeconds(1L)
        timeSource += 1.seconds
        sendBytes("stream-1")
        collector.recordActivitySample(listOf(14_000L, 2_000L))

        val firstRead = collector.readActivity()
        assertEquals(
            expected = ACTIVITY_SAMPLE_INTERVAL_SECONDS,
            actual = firstRead.history.intervalSeconds,
        )
        assertEquals(
            expected = ACTIVITY_HISTORY_POINTS,
            actual = firstRead.history.usenetBytesPerSecond.size,
        )
        assertEquals(
            expected = 0L,
            actual = firstRead.history.usenetBytesPerSecond.first(),
        )
        assertEquals(
            expected = 3_000L,
            actual = firstRead.history.usenetBytesPerSecond.last(),
        )
        assertEquals(
            expected = 2_000L,
            actual = firstRead.poolHistory(0).last(),
        )
        assertEquals(
            expected = 1_000L,
            actual = firstRead.poolHistory(1).last(),
        )
        assertEquals(
            expected = 1_000L,
            actual = firstRead.history.streamBytesPerSecond.last(),
        )

        var totalBytes = 14_000L
        repeat(ACTIVITY_HISTORY_POINTS) { index ->
            now = now.plusSeconds(ACTIVITY_SAMPLE_INTERVAL_SECONDS.toLong())
            timeSource += ACTIVITY_SAMPLE_INTERVAL_SECONDS.seconds
            totalBytes += (index + 1) * ACTIVITY_SAMPLE_INTERVAL_SECONDS * 1_000L
            collector.recordActivitySample(listOf(totalBytes, 2_000L))
        }

        val rolled = collector.readActivity()
        assertEquals(
            expected = ACTIVITY_HISTORY_POINTS,
            actual = rolled.history.usenetBytesPerSecond.size,
        )
        assertEquals(
            expected = 1_000L,
            actual = rolled.history.usenetBytesPerSecond.first(),
        )
        assertEquals(
            expected = ACTIVITY_HISTORY_POINTS * 1_000L,
            actual = rolled.history.usenetBytesPerSecond.last(),
        )
    }

    @Test
    fun `activity sampling uses monotonic time and clears stale history after a long sleep`() {
        collector.recordActivitySample(listOf(5_000L))
        collector.recordActivitySample(listOf(9_000L))
        assertTrue(collector.readActivity().history.usenetBytesPerSecond.all { it == 0L })

        // A backward wall-clock jump does not freeze monotonic sampling.
        now = now.minusSeconds(600L)
        timeSource += 2.seconds
        collector.recordActivitySample(listOf(15_000L))
        assertEquals(
            expected = 5_000L,
            actual = collector.readActivity().history.usenetBytesPerSecond.last(),
        )

        // A gap spanning the full 2-minute window clears stale points instead of keeping them beside new ones.
        timeSource += 5.minutes
        collector.recordActivitySample(listOf(15_000L))
        assertTrue(collector.readActivity().history.usenetBytesPerSecond.all { it == 0L })
    }

    @Test
    fun `probe reads do not count as active playback or stream output`() {
        start("probed")
        collector.recordActivitySample(listOf(0L))

        collector.beginProbe("probed")
        sendBytes("probed")
        collector.endProbe("probed")

        timeSource += 2.seconds
        collector.recordActivitySample(listOf(0L))

        val stream = collector.playbackStats().recentStreams.single()
        assertFalse(stream.active)
        assertEquals(
            expected = 0L,
            actual = stream.bytesServed,
        )
        assertEquals(
            expected = 0L,
            actual = collector.readActivity().history.streamBytesPerSecond.last(),
        )
    }

    @Test
    fun `a newer search failure overrides an older cached working status`() {
        val checkedAt = now.toEpochMilli()
        now = now.plusSeconds(30L)
        collector.recordIndexerQuery(
            indexerIndex = 0,
            succeeded = false,
            durationMs = 120L,
        )

        val indexer = collector.testSnapshot(
            configuredIndexers = listOf(
                ConfiguredIndexer(
                    slot = 1,
                    name = "indexer",
                    status = IndexerStatus.Working("indexer"),
                    statusCheckedAtEpochMs = checkedAt,
                ),
            ),
        ).search.indexers.single()

        assertEquals(
            expected = IndexerHealth.FAILED,
            actual = indexer.health,
        )
        assertNull(indexer.failureReason)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `runSamplingLoop seeds baseline, records periodic samples, and stops on cancellation`() = runTest {
        var bytes = 0L
        val loopCollector = StatsCollector(
            startedAt = now,
            clock = { now },
            timeSource = testScheduler.timeSource,
        )

        val job = launch {
            loopCollector.runSamplingLoop(
                usenetPoolBytes = { listOf(bytes) },
                interval = 2.seconds,
            )
        }
        runCurrent()
        assertTrue(loopCollector.readActivity().history.usenetBytesPerSecond.all { it == 0L })

        bytes = 4_000L
        advanceTimeBy(2.seconds)
        runCurrent()
        assertEquals(
            expected = 2_000L,
            actual = loopCollector.readActivity().history.usenetBytesPerSecond.last(),
        )

        job.cancel()
        runCurrent()

        bytes = 20_000L
        advanceTimeBy(4.seconds)
        runCurrent()
        assertEquals(
            expected = 2_000L,
            actual = loopCollector.readActivity().history.usenetBytesPerSecond.last(),
        )
    }
}
