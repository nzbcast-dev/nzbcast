package nzbcast.server.playback

import io.github.carterhudson.usenet.NntpServer
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import nzbcast.server.UsenetBlock
import nzbcast.server.library.BlockUsageStore
import nzbcast.server.sources.testDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class BlockUsageTrackerTest {
    @Test
    fun `flush persists deltas across restarts and enforces quota cap immediately`() {
        val store = BlockUsageStore(testDatabase())

        runTest {
            val block = UsenetBlock(
                slot = 1,
                server = NntpServer(
                    host = "block.example.com",
                    port = 563,
                    username = "user1",
                ),
                quotaGb = 1,
            )

            var liveArticles = listOf(0L)
            var liveBytes = listOf(0L)
            val tracker = BlockUsageTracker(
                blocks = listOf(block),
                store = store,
                liveArticles = { liveArticles },
                liveBytes = { liveBytes },
            )

            assertTrue(tracker.isFallbackAllowed(0))

            // Simulate 600 MB downloaded before flush.
            liveArticles = listOf(800L)
            liveBytes = listOf(600_000_000L)
            assertTrue(tracker.isFallbackAllowed(0))
            tracker.flush()

            // Simulate restart: new tracker loads 600 MB from SQLite, live counters start at 0.
            liveArticles = listOf(0L)
            liveBytes = listOf(0L)
            val restarted = BlockUsageTracker(
                blocks = listOf(block),
                store = store,
                liveArticles = { liveArticles },
                liveBytes = { liveBytes },
            )
            assertTrue(restarted.isFallbackAllowed(0))

            // Downloading another 400 MB reaches 1 GB cap immediately, even before flush.
            liveArticles = listOf(500L)
            liveBytes = listOf(400_000_000L)
            assertFalse(restarted.isFallbackAllowed(0))

            val snapshot = restarted.usageByAccountKey().getValue(block.accountKey)
            assertEquals(
                expected = 1_300L,
                actual = snapshot.articles,
            )
            assertEquals(
                expected = 1_000_000_000L,
                actual = snapshot.bytes,
            )
            assertTrue(snapshot.quotaReached)
        }
    }

    @Test
    fun `reset clears persisted and live baseline and re-enables a capped block without restart`() {
        val store = BlockUsageStore(testDatabase())

        runTest {
            val block = UsenetBlock(
                slot = 1,
                server = NntpServer(host = "block.example.com"),
                quotaGb = 1,
            )

            var liveArticles = listOf(1_000L)
            var liveBytes = listOf(1_200_000_000L)
            val tracker = BlockUsageTracker(
                blocks = listOf(block),
                store = store,
                liveArticles = { liveArticles },
                liveBytes = { liveBytes },
            )
            tracker.flush()
            assertFalse(tracker.isFallbackAllowed(0))

            tracker.reset(block.accountKey)

            assertTrue(tracker.isFallbackAllowed(0))
            val afterReset = tracker.usageByAccountKey().getValue(block.accountKey)
            assertEquals(
                expected = 0L,
                actual = afterReset.articles,
            )
            assertEquals(
                expected = 0L,
                actual = afterReset.bytes,
            )
            assertFalse(afterReset.quotaReached)

            // Subsequent downloads after reset are counted from the new baseline.
            liveArticles = listOf(1_010L)
            liveBytes = listOf(1_205_000_000L)
            (val articles, val bytes) = tracker.usageByAccountKey().getValue(block.accountKey)
            assertEquals(
                expected = 10L,
                actual = articles,
            )
            assertEquals(
                expected = 5_000_000L,
                actual = bytes,
            )
        }
    }

    @Test
    fun `multiple blocks track independently and resetting a disabled block removes its stored usage`() {
        val store = BlockUsageStore(testDatabase())

        runTest {
            val disabledKey = "disabled.example.com:563:"
            store.add(
                accountKey = disabledKey,
                host = "disabled.example.com",
                articlesDelta = 50L,
                bytesDelta = 30_000_000L,
            )

            val blockA = UsenetBlock(
                slot = 1,
                server = NntpServer(host = "a.example.com"),
                quotaGb = 1,
            )
            val blockB = UsenetBlock(
                slot = 2,
                server = NntpServer(host = "b.example.com"),
                quotaGb = null,
            )
            val tracker = BlockUsageTracker(
                blocks = listOf(
                    blockA,
                    blockB,
                ),
                store = store,
                liveArticles = {
                    listOf(
                        1_000L,
                        200L,
                    )
                },
                liveBytes = {
                    listOf(
                        1_000_000_000L,
                        150_000_000L,
                    )
                },
            )

            assertFalse(tracker.isFallbackAllowed(0))
            assertTrue(tracker.isFallbackAllowed(1))

            tracker.reset(disabledKey)

            val usage = tracker.usageByAccountKey()
            assertNull(usage[disabledKey])
            assertEquals(
                expected = 1_000L,
                actual = usage[blockA.accountKey]?.articles,
            )
            assertEquals(
                expected = 200L,
                actual = usage[blockB.accountKey]?.articles,
            )
        }
    }

    @Test
    fun `usage is flushed periodically and once more on cancellation`() {
        val store = BlockUsageStore(testDatabase())

        runBlocking {
            val block = UsenetBlock(
                slot = 1,
                server = NntpServer(host = "loop.example.com"),
            )
            var liveArticles = listOf(10L)
            var liveBytes = listOf(7_000_000L)
            val tracker = BlockUsageTracker(
                blocks = listOf(block),
                store = store,
                flushInterval = 50.milliseconds,
            )
            tracker.attachLiveSource(
                liveArticles = { liveArticles },
                liveBytes = { liveBytes },
            )

            val job = launch { tracker.runFlushLoop() }
            withTimeout(2.seconds) {
                while (store.all()[block.accountKey]?.articles != 10L) {
                    delay(25.milliseconds)
                }
            }

            // Add unflushed usage and cancel: finally block flushes it.
            liveArticles = listOf(25L)
            liveBytes = listOf(18_000_000L)
            job.cancelAndJoin()

            val persisted = store.all()[block.accountKey]
            assertEquals(
                expected = 25L,
                actual = persisted?.articles,
            )
            assertEquals(
                expected = 18_000_000L,
                actual = persisted?.bytes,
            )
        }
    }
}
