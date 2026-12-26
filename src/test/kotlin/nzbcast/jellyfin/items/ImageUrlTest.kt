package nzbcast.jellyfin.items

import kotlinx.coroutines.runBlocking
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.id
import nzbcast.jellyfin.browse.BrowseCatalog
import nzbcast.jellyfin.browse.imageUrl
import nzbcast.jellyfin.items.images.ImageType
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.shared.EpisodeSummary
import nzbcast.shared.MediaType
import nzbcast.shared.SeasonSummary
import nzbcast.shared.TitleSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageUrlTest {
    private val core = FakeCore().apply {
        addTitle(
            type = MediaType.SHOW,
            tmdbId = 1,
        )
    }
    private val images = ItemImages()
    private val catalog = BrowseCatalog(
        core = core,
        images = images,
    )
    private val showId = ItemRef.Series(1).id()

    private fun imageUrl(
        signedIn: Boolean,
        kind: String = "Primary",
    ) = runBlocking {
        catalog.imageUrl(
            itemId = showId,
            kind = kind,
            signedIn = signedIn,
            images = images,
        )
    }

    @Test
    fun `a picture not yet listed is not looked up for a client that has not signed in`() {
        assertNull(imageUrl(signedIn = false))
        assertEquals(emptyList(), core.detailCalls)
    }

    @Test
    fun `a picture looked up once is remembered`() {
        assertEquals("https://image.example/1.jpg", imageUrl(signedIn = true))
        assertEquals("https://image.example/1.jpg", imageUrl(signedIn = false))
        assertEquals(1, core.detailCalls.size)
    }

    @Test
    fun `matches image kinds regardless of case and ignores unknown kinds without calling TMDB`() {
        assertNull(
            imageUrl(
                signedIn = true,
                kind = "Banner",
            ),
        )
        assertEquals(emptyList(), core.detailCalls)
        assertEquals(
            expected = "https://image.example/1.jpg",
            actual = imageUrl(
                signedIn = true,
                kind = "primary",
            ),
        )
    }

    @Test
    fun `resolves season and episode images on cache miss for signed-in clients`() = runBlocking {
        core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 5,
            seasons = listOf(
                SeasonSummary(
                    number = 1,
                    name = "Season 1",
                    episodeCount = 1,
                ),
            ),
        )
        core.seasons[5 to 1] = listOf(
            EpisodeSummary(
                season = 1,
                number = 1,
                name = "Pilot",
                overview = "",
                stillUrl = "https://image.example/still-5-1-1.jpg",
                airDate = "2024-01-01",
                runtimeMinutes = 45,
            ),
        )
        val seasonId = ItemRef.Season(
            tmdbId = 5,
            season = 1,
        ).id()
        val episodeId = ItemRef.Episode(
            tmdbId = 5,
            season = 1,
            episode = 1,
        ).id()

        assertNull(
            catalog.imageUrl(
                itemId = episodeId,
                kind = "Primary",
                signedIn = false,
                images = images,
            ),
        )
        assertEquals(
            expected = "https://image.example/5.jpg",
            actual = catalog.imageUrl(
                itemId = seasonId,
                kind = "Primary",
                signedIn = true,
                images = images,
            ),
        )
        assertEquals(
            expected = "https://image.example/still-5-1-1.jpg",
            actual = catalog.imageUrl(
                itemId = episodeId,
                kind = "Primary",
                signedIn = true,
                images = images,
            ),
        )
    }

    @Test
    fun `summary series and movie items carry backdrop tags and remember backdrop URLs`() {
        val showSummary = TitleSummary(
            tmdbId = 10,
            type = MediaType.SHOW,
            name = "Sample Show",
            year = 2024,
            posterUrl = "https://image.tmdb.org/t/p/w342/show.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/show-bg.jpg",
        )
        val movieSummary = TitleSummary(
            tmdbId = 20,
            type = MediaType.MOVIE,
            name = "Sample Movie",
            year = 2024,
            posterUrl = "https://image.tmdb.org/t/p/w342/movie.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/movie-bg.jpg",
        )

        val seriesItem = showSummary.toSeriesItem(images)
        val movieItem = movieSummary.toMovieItem(images)

        assertEquals(1, seriesItem.backdropImageTags.size)
        assertEquals(
            expected = "https://image.tmdb.org/t/p/w1280/show-bg.jpg",
            actual = images.get(
                itemId = seriesItem.id,
                kind = ImageType.BACKDROP,
            ),
        )
        assertEquals(1, movieItem.backdropImageTags.size)
        assertEquals(
            expected = "https://image.tmdb.org/t/p/w1280/movie-bg.jpg",
            actual = images.get(
                itemId = movieItem.id,
                kind = ImageType.BACKDROP,
            ),
        )
    }

    @Test
    fun `season items expose parent backdrop id and tag from the show`() {
        val show = core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 30,
            backdropUrl = "https://image.tmdb.org/t/p/w1280/30-bg.jpg",
        )
        val season = SeasonSummary(
            number = 1,
            name = "Season 1",
            episodeCount = 8,
        ).toJellyfinItem(
            show = show,
            images = images,
        )

        assertEquals(ItemRef.Series(30).id(), season.parentBackdropItemId)
        assertEquals(1, season.parentBackdropImageTags?.size)
        assertEquals(
            expected = "https://image.tmdb.org/t/p/w1280/30-bg.jpg",
            actual = images.get(
                itemId = ItemRef.Series(30).id(),
                kind = ImageType.BACKDROP,
            ),
        )
    }
}
