package nzbcast.server.library

import kotlinx.coroutines.test.runTest
import nzbcast.shared.catalog.Ratings
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days

class OmdbRatingsStoreTest {
    private val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
    private var now = 1_000_000_000_000L
    private val store = OmdbRatingsStore(
        database = database,
        clock = { now },
    )

    @Test
    fun `saves and returns rated scores until rated ttl expires`() = runTest {
        val ratings = Ratings(
            rottenTomatoesPercent = 91,
            imdbRating = 8.4,
        )
        store.save(
            imdbId = "tt0000001",
            ratings = ratings,
        )

        now += 30.days.inWholeMilliseconds - 1L
        assertEquals(
            expected = ratings,
            actual = store.find("tt0000001"),
        )

        now += 1L
        assertNull(store.find("tt0000001"))
    }

    @Test
    fun `expires unrated entries after shorter unrated ttl`() = runTest {
        val unrated = Ratings(
            rottenTomatoesPercent = null,
            imdbRating = null,
        )
        store.save(
            imdbId = "tt0000002",
            ratings = unrated,
        )

        now += 7.days.inWholeMilliseconds - 1L
        assertEquals(
            expected = unrated,
            actual = store.find("tt0000002"),
        )

        now += 1L
        assertNull(store.find("tt0000002"))
    }

    @Test
    fun `single score counts as rated for ttl`() = runTest {
        val imdbOnly = Ratings(
            rottenTomatoesPercent = null,
            imdbRating = 7.6,
        )
        val rottenTomatoesOnly = Ratings(
            rottenTomatoesPercent = 82,
            imdbRating = null,
        )
        store.save(
            imdbId = "tt0000003",
            ratings = imdbOnly,
        )
        store.save(
            imdbId = "tt0000004",
            ratings = rottenTomatoesOnly,
        )

        now += 10.days.inWholeMilliseconds
        assertEquals(
            expected = imdbOnly,
            actual = store.find("tt0000003"),
        )
        assertEquals(
            expected = rottenTomatoesOnly,
            actual = store.find("tt0000004"),
        )
    }

    @Test
    fun `upsert refreshes scores and timestamp`() = runTest {
        store.save(
            imdbId = "tt0000005",
            ratings = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = null,
            ),
        )

        now += 6.days.inWholeMilliseconds
        val updated = Ratings(
            rottenTomatoesPercent = 88,
            imdbRating = 7.9,
        )
        store.save(
            imdbId = "tt0000005",
            ratings = updated,
        )

        now += 20.days.inWholeMilliseconds
        assertEquals(
            expected = updated,
            actual = store.find("tt0000005"),
        )
    }

    @Test
    fun `treats clock moving backward as expired`() = runTest {
        store.save(
            imdbId = "tt0000006",
            ratings = Ratings(
                rottenTomatoesPercent = 75,
                imdbRating = 7.1,
            ),
        )

        now -= 1_000L
        assertNull(store.find("tt0000006"))
    }
}
