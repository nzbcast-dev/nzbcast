package nzbcast.server.catalog

import nzbcast.server.EpisodeNumber
import nzbcast.server.catalog.tmdb.ANIMATION_GENRE_ID
import nzbcast.server.catalog.tmdb.LANGUAGE_JAPANESE
import nzbcast.server.catalog.tmdb.TmdbDetail
import nzbcast.server.catalog.tmdb.TmdbEpisodeGroup
import nzbcast.server.catalog.tmdb.TmdbGenre
import nzbcast.server.catalog.tmdb.TmdbSeason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AnimeSeasonLayoutTest {
    private val animeDetail = TmdbDetail(
        id = 100,
        name = "Sample Anime",
        originalLanguage = LANGUAGE_JAPANESE,
        genres = listOf(
            TmdbGenre(
                id = ANIMATION_GENRE_ID,
                name = "Animation",
            ),
        ),
        seasons = listOf(
            TmdbSeason(
                seasonNumber = 0,
                name = "Specials",
                episodeCount = 2,
            ),
            TmdbSeason(
                seasonNumber = 1,
                name = "Season 1",
                episodeCount = 4,
            ),
        ),
    )

    private val twoSeasonGroup = TmdbEpisodeGroup(
        id = "grp-1",
        name = "Seasons",
        type = 7,
        groups = listOf(
            TmdbEpisodeGroup.Season(
                name = "Specials",
                order = 0,
                episodes = listOf(
                    TmdbEpisodeGroup.Episode(
                        order = 0,
                        seasonNumber = 0,
                        episodeNumber = 1,
                        name = "OVA",
                    ),
                ),
            ),
            TmdbEpisodeGroup.Season(
                name = "Season 1",
                order = 1,
                episodes = listOf(
                    TmdbEpisodeGroup.Episode(
                        order = 0,
                        seasonNumber = 1,
                        episodeNumber = 1,
                        name = "Ep 1",
                        stillPath = "/s1.jpg",
                        runtime = 24,
                    ),
                    TmdbEpisodeGroup.Episode(
                        order = 1,
                        seasonNumber = 1,
                        episodeNumber = 2,
                        name = "Ep 2",
                        runtime = 24,
                    ),
                ),
            ),
            TmdbEpisodeGroup.Season(
                name = "Season 2",
                order = 2,
                episodes = listOf(
                    TmdbEpisodeGroup.Episode(
                        order = 0,
                        seasonNumber = 1,
                        episodeNumber = 3,
                        name = "Ep 3",
                        stillPath = "/s3.jpg",
                        runtime = 24,
                    ),
                    TmdbEpisodeGroup.Episode(
                        order = 1,
                        seasonNumber = 1,
                        episodeNumber = 4,
                        name = "Ep 4",
                        runtime = 24,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `splits single TMDB season into TV seasons and keeps Specials last`() {
        val layout = assertNotNull(
            AnimeSeasonLayout.from(
                detail = animeDetail,
                group = twoSeasonGroup,
            ),
        )

        assertEquals(
            expected = listOf(1, 2, 0),
            actual = layout.seasons.map { it.number },
        )
        assertEquals(
            expected = listOf(2, 2, 2),
            actual = layout.seasons.map { it.episodeCount },
        )
        assertEquals(
            expected = EpisodeNumber(
                season = 1,
                episode = 3,
            ),
            actual = layout.toTmdb(
                EpisodeNumber(
                    season = 2,
                    episode = 1,
                ),
            ),
        )
        assertEquals(
            expected = EpisodeNumber(
                season = 2,
                episode = 2,
            ),
            actual = layout.toPresented(
                EpisodeNumber(
                    season = 1,
                    episode = 4,
                ),
            ),
        )
        assertEquals(
            expected = EpisodeNumber(
                season = 0,
                episode = 1,
            ),
            actual = layout.toTmdb(
                EpisodeNumber(
                    season = 0,
                    episode = 1,
                ),
            ),
        )

        val seasonTwo = assertNotNull(layout.episodes(2))
        assertEquals(
            expected = listOf(1, 2),
            actual = seasonTwo.map { it.number },
        )
        assertEquals(
            expected = listOf("Ep 3", "Ep 4"),
            actual = seasonTwo.map { it.name },
        )
        assertEquals(
            expected = "$STILL_BASE_URL/s3.jpg",
            actual = seasonTwo.first().stillUrl,
        )
    }

    @Test
    fun `returns null when group has only one regular season`() {
        val singleGroup = twoSeasonGroup.copy(groups = listOf(twoSeasonGroup.groups[1]))

        assertNull(
            AnimeSeasonLayout.from(
                detail = animeDetail,
                group = singleGroup,
            ),
        )
    }

    @Test
    fun `returns null when group does not cover every regular TMDB episode`() {
        val incomplete = twoSeasonGroup.copy(
            groups = listOf(
                twoSeasonGroup.groups[1],
                twoSeasonGroup.groups[2].copy(episodes = twoSeasonGroup.groups[2].episodes.take(1)),
            ),
        )

        assertNull(
            AnimeSeasonLayout.from(
                detail = animeDetail,
                group = incomplete,
            ),
        )
    }

    @Test
    fun `returns null when a TMDB episode appears in two groups`() {
        val duplicate = twoSeasonGroup.copy(
            groups = listOf(
                twoSeasonGroup.groups[1],
                twoSeasonGroup.groups[2].copy(
                    episodes = listOf(
                        TmdbEpisodeGroup.Episode(
                            order = 0,
                            seasonNumber = 1,
                            episodeNumber = 2,
                        ),
                        TmdbEpisodeGroup.Episode(
                            order = 1,
                            seasonNumber = 1,
                            episodeNumber = 3,
                        ),
                        TmdbEpisodeGroup.Episode(
                            order = 2,
                            seasonNumber = 1,
                            episodeNumber = 4,
                        ),
                    ),
                ),
            ),
        )

        assertNull(
            AnimeSeasonLayout.from(
                detail = animeDetail,
                group = duplicate,
            ),
        )
    }

    @Test
    fun `returns null when a regular group includes a TMDB special`() {
        val specialInRegular = twoSeasonGroup.copy(
            groups = listOf(
                twoSeasonGroup.groups[1].copy(
                    episodes = listOf(
                        TmdbEpisodeGroup.Episode(
                            order = 0,
                            seasonNumber = 0,
                            episodeNumber = 1,
                        ),
                    ) + twoSeasonGroup.groups[1].episodes,
                ),
                twoSeasonGroup.groups[2],
            ),
        )

        assertNull(
            AnimeSeasonLayout.from(
                detail = animeDetail,
                group = specialInRegular,
            ),
        )
    }

    @Test
    fun `returns null when episode group numbering matches TMDB identically`() {
        val twoSeasonDetail = animeDetail.copy(
            seasons = listOf(
                TmdbSeason(
                    seasonNumber = 1,
                    name = "Season 1",
                    episodeCount = 1,
                ),
                TmdbSeason(
                    seasonNumber = 2,
                    name = "Season 2",
                    episodeCount = 1,
                ),
            ),
        )
        val identicalGroup = TmdbEpisodeGroup(
            id = "grp-same",
            name = "Seasons",
            type = 7,
            groups = listOf(
                TmdbEpisodeGroup.Season(
                    name = "Season 1",
                    order = 1,
                    episodes = listOf(
                        TmdbEpisodeGroup.Episode(
                            order = 0,
                            seasonNumber = 1,
                            episodeNumber = 1,
                        ),
                    ),
                ),
                TmdbEpisodeGroup.Season(
                    name = "Season 2",
                    order = 2,
                    episodes = listOf(
                        TmdbEpisodeGroup.Episode(
                            order = 0,
                            seasonNumber = 2,
                            episodeNumber = 1,
                        ),
                    ),
                ),
            ),
        )

        assertNull(
            AnimeSeasonLayout.from(
                detail = twoSeasonDetail,
                group = identicalGroup,
            ),
        )
    }
}
