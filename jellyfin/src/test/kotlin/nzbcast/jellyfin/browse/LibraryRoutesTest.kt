package nzbcast.jellyfin.browse

import kotlinx.coroutines.runBlocking
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.EpisodeItem
import nzbcast.jellyfin.items.MovieItem
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.playback.PlaybackCoordinator
import nzbcast.jellyfin.playback.PlaybackSessions
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.SeasonSummary
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LibraryRoutesTest {
    private val core = FakeCore()
    private val images = ItemImages()
    private var idCounter = 0
    private val sessions = PlaybackSessions(
        core = core,
        nextId = { "ms-${++idCounter}" },
    )
    private val routes = LibraryRoutes(
        core = core,
        images = images,
        catalog = BrowseCatalog(
            core = core,
            images = images,
        ),
        titles = TitleLists(
            core = core,
            images = images,
        ),
        playback = PlaybackCoordinator(
            core = core,
            sessions = sessions,
        ),
    )

    @Test
    fun `itemDetail attaches available sources with compact labels for movies and episodes`() = runBlocking {
        core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 3,
            name = "Sample Movie",
        )
        core.sourcesByTarget[PlayTarget.Movie(3)] = listOf(
            Source(
                id = "m1",
                releaseName = "Sample.Movie.2160p-GroupA",
                sizeBytes = 8_000_000_000L,
                ageDays = 5,
                resolution = 2160,
                releaseGroup = "GroupA",
                previouslyFailed = false,
            ),
        )

        core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 7,
            name = "Sample Show",
            seasons = listOf(
                SeasonSummary(
                    number = 1,
                    name = "Season 1",
                    episodeCount = 1,
                ),
            ),
        )
        core.seasons[7 to 1] = listOf(
            EpisodeSummary(
                season = 1,
                number = 1,
                name = "Pilot",
                overview = "",
                airDate = null,
                stillUrl = null,
                runtimeMinutes = 45,
            ),
        )
        core.sourcesByTarget[PlayTarget.Episode(
            tmdbId = 7,
            season = 1,
            episode = 1,
        )] = listOf(
            Source(
                id = "e1",
                releaseName = "[GroupB] Sample Show - 01 (1080p)",
                sizeBytes = 2_000_000_000L,
                ageDays = 2,
                resolution = 1080,
                releaseGroup = "GroupB",
                previouslyFailed = false,
            ),
        )

        val movieFound = assertIs<ItemLookup.Found>(routes.itemDetail(ItemRef.Movie(3)))
        val movie = assertIs<MovieItem>(movieFound.item)
        assertEquals(listOf("2160p · 8.0 GB · GroupA"), movie.mediaSources?.map { it.name })

        val episodeFound = assertIs<ItemLookup.Found>(
            routes.itemDetail(
                ItemRef.Episode(
                    tmdbId = 7,
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        val episode = assertIs<EpisodeItem>(episodeFound.item)
        assertEquals(listOf("1080p · 2.0 GB · GroupB"), episode.mediaSources?.map { it.name })
    }

    @Test
    fun `itemDetail keeps the placeholder source when no releases are available`() = runBlocking {
        core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 9,
            name = "Sample Movie",
        )

        val found = assertIs<ItemLookup.Found>(routes.itemDetail(ItemRef.Movie(9)))
        val movie = assertIs<MovieItem>(found.item)

        assertEquals(listOf(ItemRef.Movie(9).id()), movie.mediaSources?.map { it.id })
        assertEquals(listOf("Sample Movie"), movie.mediaSources?.map { it.name })
    }

    @Test
    fun `itemDetail treats an empty season as missing`() = runBlocking {
        core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 11,
            name = "Sample Show",
            seasons = listOf(
                SeasonSummary(
                    number = 1,
                    name = "Season 1",
                    episodeCount = 0,
                ),
            ),
        )

        val lookup = routes.itemDetail(
            ItemRef.Season(
                tmdbId = 11,
                season = 1,
            ),
        )

        assertEquals(ItemLookup.Missing, lookup)
    }
}
