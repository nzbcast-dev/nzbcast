package nzbcast.jellyfin.browse

import kotlinx.coroutines.runBlocking
import nzbcast.api.FrontendSettings
import nzbcast.api.MediaChapter
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.browse.query.ItemsQuery
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.ChapterInfo
import nzbcast.jellyfin.items.EpisodeItem
import nzbcast.jellyfin.items.MovieItem
import nzbcast.jellyfin.items.SeriesItem
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.libraryViews
import nzbcast.jellyfin.playback.PlaybackCoordinator
import nzbcast.jellyfin.playback.PlaybackSessions
import nzbcast.jellyfin.system.SystemRoutes
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.SeasonSummary
import nzbcast.shared.catalog.TrendingList
import nzbcast.shared.library.ResumePoint
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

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

    @Test
    fun `disabling the anime library moves anime into Shows across detail, trending, favorites, and resume`() =
        runBlocking {
            core.frontendSettings = FrontendSettings(
                serverName = "Living Room",
                animeLibraryEnabled = false,
            )
            val anime = core.addTitle(
                type = MediaType.SHOW,
                tmdbId = 21,
                name = "Sample Anime",
                anime = true,
                inMyList = true,
                resume = ResumePoint(
                    target = PlayTarget.Episode(
                        tmdbId = 21,
                        season = 1,
                        episode = 1,
                    ),
                    positionSeconds = 120.0,
                ),
            )
            val drama = core.addTitle(
                type = MediaType.SHOW,
                tmdbId = 22,
                name = "Sample Drama",
                anime = false,
            )
            core.seasons[21 to 1] = listOf(
                EpisodeSummary(
                    season = 1,
                    number = 1,
                    name = "Episode 1",
                    overview = "",
                    airDate = null,
                    stillUrl = null,
                    runtimeMinutes = 24,
                    positionSeconds = 120.0,
                ),
            )
            core.trendingByList[TrendingList.SHOWS] = listOf(drama.summary)
            core.trendingByList[TrendingList.ANIME] = listOf(anime.summary)
            core.saved = listOf(anime.summary)
            core.started = listOf(anime.summary)

            assertEquals(
                expected = listOf("Shows", "Movies"),
                actual = libraryViews(animeLibraryEnabled = false).map { it.name },
            )
            assertEquals(
                expected = "Living Room",
                actual = SystemRoutes(core).user().serverName,
            )

            val found = assertIs<ItemLookup.Found>(routes.itemDetail(ItemRef.Series(21)))
            val series = assertIs<SeriesItem>(found.item)
            assertEquals(ItemRef.ShowsView.id(), series.parentId)

            val catalog = BrowseCatalog(
                core = core,
                images = images,
            )
            val page = itemsPage(
                query = ItemsQuery(parent = ItemRef.ShowsView),
                core = core,
                images = images,
                catalog = catalog,
            )
            assertEquals(
                expected = listOf("Sample Drama", "Sample Anime"),
                actual = page?.items?.map { it.name },
            )
            assertEquals(
                expected = listOf(ItemRef.ShowsView.id(), ItemRef.ShowsView.id()),
                actual = page?.items?.map { assertIs<SeriesItem>(it).parentId },
            )

            val favorites = catalog.favorites(
                ItemsQuery(
                    parent = ItemRef.ShowsView,
                    isFavorite = true,
                ),
            )
            assertEquals(listOf("Sample Anime"), favorites.map { it.name })

            val resume = core.continueItems(
                images = images,
                only = ItemRef.ShowsView,
                started = true,
            )
            assertEquals(listOf("Episode 1"), resume.map { it.name })
        }

    @Test
    fun `itemDetail attaches probed chapters once PlaybackInfo has probed the movie`() = runBlocking {
        core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 77,
            name = "Sample Movie",
        )
        val ref = ItemRef.Movie(77)
        val target = PlayTarget.Movie(77)

        val beforeProbe = assertIs<MovieItem>(assertIs<ItemLookup.Found>(routes.itemDetail(ref)).item)
        assertNull(beforeProbe.chapters)

        val media = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "h264",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "eng",
                ),
            ),
            durationSeconds = 3600.0,
            chapters = listOf(
                MediaChapter(title = "Opening", startSeconds = 0.0, endSeconds = 120.0),
                MediaChapter(title = "Act Two", startSeconds = 120.0, endSeconds = 3600.0),
            ),
        )
        core.probes["stream1"] = media
        core.trackChoices[media] = TrackChoice(
            audioIndex = 1,
            subtitleIndex = null,
        )
        PlaybackCoordinator(
            core = core,
            sessions = sessions,
        ).playbackInfo(
            itemId = ref.id(),
            target = target,
        )

        val afterProbe = assertIs<MovieItem>(assertIs<ItemLookup.Found>(routes.itemDetail(ref)).item)
        assertEquals(
            expected = listOf(
                ChapterInfo(startPositionTicks = 0L, name = "Opening"),
                ChapterInfo(startPositionTicks = 1_200_000_000L, name = "Act Two"),
            ),
            actual = afterProbe.chapters,
        )
    }
}
