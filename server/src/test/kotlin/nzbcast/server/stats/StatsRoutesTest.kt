package nzbcast.server.stats

import io.github.carterhudson.usenet.NntpServer
import io.github.carterhudson.usenet.PoolStats
import io.github.carterhudson.usenet.UsenetClient
import kotlinx.coroutines.test.runTest
import nzbcast.server.Settings
import nzbcast.server.library.BlockUsageStore
import nzbcast.server.sources.testDatabase
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class StatsRoutesTest {
    private val blockUsage = BlockUsageStore(testDatabase())

    private fun routes(vararg environment: Pair<String, String>) = StatsRoutes(
        settings = Settings.fromEnvironment(
            mapOf(
                "HOME" to "/nonexistent",
                *environment,
            ),
        ),
        collector = StatsCollector(),
        blockUsageStore = blockUsage,
    )

    @Test
    fun `a block keeps its number and shows saved usage apart from what was downloaded since the start`() = runTest {
        val routes = routes(
            "USENET_HOST" to "news.example.com",
            "USENET_BLOCK_1_HOST" to "off.example.com",
            "USENET_BLOCK_1_ENABLED" to "false",
            "USENET_BLOCK_2_HOST" to "block.example.com",
            "USENET_BLOCK_2_QUOTA_GB" to "1",
        )
        val accountKey = Settings.fromEnvironment(
            mapOf(
                "HOME" to "/nonexistent",
                "USENET_BLOCK_2_HOST" to "block.example.com",
            ),
        ).usenetBlocks.single().accountKey
        blockUsage.add(
            accountKey = accountKey,
            host = "block.example.com",
            articlesDelta = 3L,
            bytesDelta = 1_000_000_000L,
        )

        val pools = routes.snapshot().usenetPools
        assertEquals(
            expected = listOf("Primary", "Block 2"),
            actual = pools.map { it.label },
        )
        val block = pools.last()
        assertEquals(
            expected = 1_000_000_000L,
            actual = block.bytes,
        )
        assertEquals(
            expected = 0L,
            actual = block.bytesSinceStart,
        )
        assertEquals(
            expected = ACTIVITY_HISTORY_POINTS,
            actual = block.bytesPerSecondHistory.size,
        )
        assertTrue(block.quotaReached)
    }

    @Test
    fun `open connections count those in use and idle but never exceed the limit`() {
        val quiet = PoolStats(
            maxConnections = 100,
            activeConnections = 3,
            idleConnections = 20,
            articles = 0L,
            bytes = 0L,
        )
        assertEquals(
            expected = 23,
            actual = quiet.openConnections,
        )

        val handingBack = quiet.copy(
            activeConnections = 100,
            idleConnections = 1,
        )
        assertEquals(
            expected = 100,
            actual = handingBack.openConnections,
        )
    }

    @Test
    fun `usenet pool stats include live pool capacities and historical per-pool download rates`() = runTest {
        val timeSource = TestTimeSource()
        val now = Instant.ofEpochSecond(5_000L)
        val collector = StatsCollector(
            startedAt = now,
            clock = { now },
            timeSource = timeSource,
        )
        collector.recordActivitySample(listOf(0L, 0L))
        timeSource += 2.seconds
        collector.recordActivitySample(listOf(20_000_000L, 4_000_000L))

        val usenetClient = UsenetClient(
            server = NntpServer(
                host = "news.example.com",
                port = 563,
                tls = true,
                connections = 50,
            ),
            fallbacks = listOf(
                NntpServer(
                    host = "block.example.com",
                    port = 563,
                    tls = true,
                    connections = 12,
                ),
            ),
        )
        val routes = StatsRoutes(
            settings = Settings.fromEnvironment(
                mapOf(
                    "HOME" to "/nonexistent",
                    "USENET_HOST" to "news.example.com",
                    "USENET_BLOCK_1_HOST" to "block.example.com",
                ),
            ),
            collector = collector,
            usenet = usenetClient,
            blockUsageStore = blockUsage,
        )

        val snapshot = routes.snapshot()
        assertEquals(
            expected = 12_000_000L,
            actual = snapshot.activity.usenetBytesPerSecond.last(),
        )
        assertEquals(
            expected = listOf(50, 12),
            actual = snapshot.usenetPools.map { it.maxConnections },
        )
        assertEquals(
            expected = 10_000_000L,
            actual = snapshot.usenetPools[0].bytesPerSecond,
        )
        assertEquals(
            expected = 2_000_000L,
            actual = snapshot.usenetPools[1].bytesPerSecond,
        )
        assertEquals(
            expected = 10_000_000L,
            actual = snapshot.usenetPools[0].bytesPerSecondHistory.last(),
        )
        assertEquals(
            expected = 2_000_000L,
            actual = snapshot.usenetPools[1].bytesPerSecondHistory.last(),
        )
        usenetClient.close()
    }

    @Test
    fun `an indexer keeps its number and never shows its address when that has no readable host`() = runTest {
        val indexers = routes(
            "NEWZNAB_URL" to "https://first.example/api",
            "NEWZNAB_API_KEY" to "key",
            "NEWZNAB_ENABLED" to "false",
            "NEWZNAB_2_URL" to "http://my_indexer:5076/api?apikey=secret",
            "NEWZNAB_2_API_KEY" to "key",
            "NEWZNAB_3_URL" to "https://third.example/api",
            "NEWZNAB_3_API_KEY" to "key",
        ).snapshot().search.indexers

        assertEquals(
            expected = listOf(2 to "Indexer 2", 3 to "third.example"),
            actual = indexers.map { it.slot to it.name },
        )
    }
}
