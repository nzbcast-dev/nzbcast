package nzbcast.server.library

import kotlinx.coroutines.test.runTest
import nzbcast.server.sources.testDatabase
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlockUsageStoreTest {
    @Test
    fun `add accumulates articles and bytes and survives reopening the database`() {
        val file = createTempDirectory().resolve("library.db")
        val accountKey = "block.example.com:563:user1"

        runTest {
            var now = 1_000L
            val firstStore = BlockUsageStore(
                database = LibraryDatabase.open(file),
                clock = { now },
            )
            firstStore.add(
                accountKey = accountKey,
                host = "block.example.com",
                articlesDelta = 10L,
                bytesDelta = 7_500_000L,
            )

            now = 2_000L
            firstStore.add(
                accountKey = accountKey,
                host = "block.example.com",
                articlesDelta = 5L,
                bytesDelta = 3_500_000L,
            )

            val reopenedStore = BlockUsageStore(
                database = LibraryDatabase.open(file),
                clock = { now },
            )

            assertEquals(
                expected = BlockUsageTotals(
                    accountKey = accountKey,
                    host = "block.example.com",
                    articles = 15L,
                    bytes = 11_000_000L,
                    updatedAt = 2_000L,
                ),
                actual = reopenedStore.loadAllBlocking()[accountKey],
            )
        }
    }

    @Test
    fun `reset clears one account without touching others`() {
        val store = BlockUsageStore(testDatabase())
        val firstAccountKey = "a.example.com:563:"
        val secondAccountKey = "b.example.com:563:user"

        runTest {
            store.add(
                accountKey = firstAccountKey,
                host = "a.example.com",
                articlesDelta = 20L,
                bytesDelta = 10_000_000L,
            )
            store.add(
                accountKey = secondAccountKey,
                host = "b.example.com",
                articlesDelta = 30L,
                bytesDelta = 20_000_000L,
            )

            store.reset(firstAccountKey)

            val remaining = store.all()
            assertNull(remaining[firstAccountKey])
            assertEquals(
                expected = 30L,
                actual = remaining[secondAccountKey]?.articles,
            )
        }
    }

    @Test
    fun `zero deltas are ignored`() {
        val store = BlockUsageStore(testDatabase())

        runTest {
            store.add(
                accountKey = "a.example.com:563:",
                host = "a.example.com",
                articlesDelta = 0L,
                bytesDelta = 0L,
            )

            assertEquals(
                expected = emptyMap(),
                actual = store.all(),
            )
        }
    }
}
