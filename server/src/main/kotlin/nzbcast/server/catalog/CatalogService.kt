package nzbcast.server.catalog

import kotlinx.coroutines.CancellationException
import nzbcast.api.DEFAULT_TITLE_COUNT
import nzbcast.api.Outcome
import nzbcast.server.EpisodeNumber
import nzbcast.server.library.EpisodeProgress
import nzbcast.server.UpstreamService
import nzbcast.server.catalog.omdb.NO_RATINGS
import nzbcast.server.catalog.omdb.OmdbClient
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.catalog.tmdb.TmdbDetail
import nzbcast.server.catalog.tmdb.TmdbEpisode
import nzbcast.server.catalog.tmdb.TmdbPage
import nzbcast.server.library.MyListStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.library.ProgressStore
import nzbcast.shared.catalog.AnimeFilter
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.Genre
import nzbcast.shared.library.SeriesWatchedChange
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.Ratings
import kotlin.math.roundToInt
import nzbcast.shared.catalog.SeasonSummary
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleList
import nzbcast.shared.catalog.TitleOrder
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.catalog.TrendingList
import java.util.concurrent.ConcurrentHashMap

/** omdb is null when no OMDb key is configured; titles then have no scores. */
class CatalogService(
    private val tmdb: TmdbClient,
    private val omdb: OmdbClient?,
    private val progress: ProgressStore,
    private val myList: MyListStore,
    private val unavailable: UnavailableStore,
    private val trendingTitles: TrendingTitles = TrendingTitles(
        tmdb = tmdb,
        region = Region.DEFAULT,
        sources = TrendingSource.ALL,
    ),
    private val titleLists: TitleListCache = TitleListCache(),
    private val animeSeasons: AnimeSeasonResolver? = null,
) {
    private val genreCache = ConcurrentHashMap<MediaType, List<Genre>>()

    suspend fun trending(list: TrendingList): Outcome<List<TitleSummary>> = tmdbCall { trendingTitles.titles(list) }

    suspend fun genres(type: MediaType? = null): Outcome<List<Genre>> = tmdbCall {
        if (type != null) return@tmdbCall genresFor(type)
        (genresFor(MediaType.MOVIE) + genresFor(MediaType.SHOW))
            .distinctBy { it.id }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun byGenres(
        type: MediaType,
        genreIds: List<Int>,
        anime: AnimeFilter = AnimeFilter.INCLUDED,
        order: TitleOrder = TitleOrder(),
        count: Int = DEFAULT_TITLE_COUNT,
    ): Outcome<TitleList> = tmdbCall {
        if (genreIds.isEmpty()) return@tmdbCall NO_TITLES

        titleLists.load(
            key = listOf(type, genreIds, anime, order),
            count = count,
            readPage = { page ->
                tmdb.discover(
                    type = type,
                    genreIds = genreIds,
                    animeOnly = anime == AnimeFilter.ONLY,
                    order = order,
                    page = page,
                )
            },
            titlesOf = { page ->
                page.copy(results = page.results.filter { anime != AnimeFilter.EXCLUDED || !it.isAnime })
                    .toSummaries(endpointType = type)
            },
        )
    }

    private suspend fun genresFor(type: MediaType): List<Genre> {
        genreCache[type]?.let { return it }
        val loaded = when (type) {
            MediaType.MOVIE -> tmdb.movieGenres()
            MediaType.SHOW -> tmdb.showGenres()
        }.genres
            .map { genre ->
                Genre(
                    id = genre.id,
                    name = genre.name,
                )
            }
            .sortedBy { it.name.lowercase() }
        genreCache[type] = loaded
        return loaded
    }

    suspend fun search(
        query: String,
        type: MediaType? = null,
        genreIds: List<Int> = emptyList(),
        count: Int = DEFAULT_TITLE_COUNT,
    ): Outcome<TitleList> = tmdbCall {
        titleLists.load(
            key = listOf(query, type, genreIds),
            count = count,
            // TMDB cannot search within a genre, so few results on a page may match.
            maxPages = if (genreIds.isEmpty()) TMDB_MAX_PAGES else MAX_GENRE_SEARCH_PAGES,
            readPage = { page ->
                tmdb.search(
                    query = query,
                    type = type,
                    page = page,
                )
            },
            titlesOf = { page ->
                page.copy(results = page.results.filter { it.genreIds.containsAll(genreIds) })
                    .toSummaries(endpointType = type)
            },
        )
    }

    suspend fun episodes(
        showId: Int,
        season: Int,
    ): Outcome<List<EpisodeSummary>> = tmdbCall {
        val layout = if (season > 0) animeSeasons?.lookup(showId)?.layoutOrThrow() else null
        if (layout != null) {
            val episodeProgress = progress.allEpisodeProgress(showId)
            val unavailableEpisodes = unavailable.allUnavailableEpisodes(showId)

            return@tmdbCall layout.episodes(season).orEmpty().map { episode ->
                val tmdbNumber = layout.toTmdb(
                    EpisodeNumber(
                        season = episode.season,
                        episode = episode.number,
                    ),
                )
                val watched = episodeProgress[tmdbNumber]
                episode.copy(
                    watchedFraction = watched?.watchedFraction ?: 0.0,
                    positionSeconds = watched?.positionSeconds ?: 0.0,
                    lastPlayedAt = watched?.lastPlayedAt,
                    unavailable = tmdbNumber in unavailableEpisodes,
                )
            }
        }

        tmdb.season(
            showId = showId,
            season = season,
        ).episodes.map { it.toEpisodeSummary() }.withProgress(
            progress.episodeProgress(
                showId = showId,
                season = season,
            ),
        ).withUnavailable(
            unavailable.unavailableEpisodes(
                showId = showId,
                season = season,
            ),
        )
    }

    suspend fun detail(
        type: MediaType,
        tmdbId: Int,
    ): Outcome<TitleDetail> = tmdbCall {
        val detail = when (type) {
            MediaType.MOVIE -> tmdb.movie(tmdbId)
            MediaType.SHOW -> tmdb.show(tmdbId)
        }
        val imdbId = detail.imdbId
        val baseDetail = detail.toTitleDetail(
            type = type,
            ratings = imdbId?.let { omdb?.ratings(it) } ?: NO_RATINGS,
            preferredLogoLanguage = tmdb.artworkLanguage,
        )

        val layout = if (type == MediaType.SHOW) animeSeasons?.lookup(detail)?.layoutOrThrow() else null
        val presentedSeasons = layout?.seasons ?: baseDetail.seasons

        val snapshot = progress.titleProgressSnapshot(
            type = type,
            tmdbId = tmdbId,
            seasons = presentedSeasons,
            mapEpisode = if (layout != null) layout::toPresented else { episode -> episode },
        )
        val seasons = presentedSeasons.map {
            it.copy(watchedEpisodeCount = snapshot.watchedEpisodeCounts[it.number] ?: 0)
        }
        baseDetail.copy(
            seasons = seasons,
            inMyList = myList.contains(
                type = type,
                tmdbId = tmdbId,
            ),
            resume = snapshot.resume,
            lastPlayedAt = snapshot.lastPlayedAt,
            unavailable = type == MediaType.MOVIE && unavailable.isMovieUnavailable(tmdbId),
            watched = when (type) {
                MediaType.MOVIE -> snapshot.isMovieWatched
                MediaType.SHOW -> seasons.regular().let { regular ->
                    regular.isNotEmpty() && regular.all { it.watchedEpisodeCount >= it.episodeCount }
                }
            },
        )
    }

    /** Marks a season, or every regular season, of a show watched or unwatched. */
    suspend fun setSeriesWatched(change: SeriesWatchedChange): Outcome<Unit> = tmdbCall {
        val detail = tmdb.show(change.title.tmdbId)
        val layout = animeSeasons?.lookup(detail)?.layoutOrThrow()
        if (layout != null) {
            val targetSeasons = change.season?.let { number ->
                layout.seasons.filter { it.number == number }
            } ?: layout.seasons.regular()
            val tmdbEpisodes = targetSeasons
                .sortedBy { it.number }
                .flatMap { season ->
                    (1..season.episodeCount).map { number ->
                        layout.toTmdb(
                            EpisodeNumber(
                                season = season.number,
                                episode = number,
                            ),
                        )
                    }
                }
            progress.setEpisodesWatched(
                title = change.title,
                episodes = tmdbEpisodes,
                watched = change.watched,
            )
            return@tmdbCall
        }

        val seasons = detail.toTitleDetail(
            type = MediaType.SHOW,
            ratings = NO_RATINGS,
        ).seasons
        progress.setSeasonsWatched(
            title = change.title,
            seasons = change.season?.let { number -> seasons.filter { it.number == number } } ?: seasons.regular(),
            watched = change.watched,
        )
    }
}

/** The layout, if any. A failed lookup throws, which [tmdbCall] reports as unavailable. */
private fun LayoutLookup.layoutOrThrow(): AnimeSeasonLayout? = when (this) {
    is LayoutLookup.Ready -> layout
    is LayoutLookup.Failed -> error(reason)
}

private suspend fun <T> tmdbCall(block: suspend () -> T): Outcome<T> = try {
    Outcome.Ok(block())
} catch (exception: CancellationException) {
    throw exception
} catch (exception: Exception) {
    Outcome.Unavailable(
        service = UpstreamService.TMDB,
        reason = exception.message ?: exception::class.simpleName.orEmpty(),
    )
}

internal const val TMDB_MEDIA_TYPE_MOVIE = "movie"
internal const val TMDB_MEDIA_TYPE_TV = "tv"
private const val POSTER_BASE_URL = "https://image.tmdb.org/t/p/w342"
private const val BACKDROP_BASE_URL = "https://image.tmdb.org/t/p/w1280"
private const val LOGO_BASE_URL = "https://image.tmdb.org/t/p/original" // logos are small files, and shown large
internal const val STILL_BASE_URL = "https://image.tmdb.org/t/p/w300"

private fun List<EpisodeSummary>.withUnavailable(numbers: Set<Int>) =
    map { it.copy(unavailable = it.number in numbers) }

internal fun TmdbEpisode.toEpisodeSummary() = EpisodeSummary(
    season = seasonNumber,
    number = episodeNumber,
    name = name,
    overview = overview,
    stillUrl = stillPath?.let { "$STILL_BASE_URL$it" },
    airDate = airDate,
    runtimeMinutes = runtime,
)

/** Drops people and anything without a name; TMDB's multi endpoints mix them in. */
internal fun TmdbPage.toSummaries(endpointType: MediaType? = null): List<TitleSummary> = results.mapNotNull { result ->
    val type = when (result.mediaType) {
        TMDB_MEDIA_TYPE_MOVIE -> MediaType.MOVIE
        TMDB_MEDIA_TYPE_TV -> MediaType.SHOW
        null -> endpointType ?: return@mapNotNull null
        else -> return@mapNotNull null
    }
    TitleSummary(
        tmdbId = result.id,
        type = type,
        name = result.title ?: result.name ?: return@mapNotNull null,
        year = result.date?.take(4)?.toIntOrNull(),
        posterUrl = result.posterPath?.let { "$POSTER_BASE_URL$it" },
        backdropUrl = result.backdropPath?.let { "$BACKDROP_BASE_URL$it" },
        releaseDate = result.date,
    )
}

private const val MAX_GENRE_SEARCH_PAGES = 10

private val NO_TITLES = TitleList(
    titles = emptyList(),
    total = 0,
)

private const val MIN_TMDB_VOTES = 50

/** One row's worth. */
private const val MAX_SIMILAR = 20

internal fun TmdbDetail.toTitleDetail(
    type: MediaType,
    ratings: Ratings,
    preferredLogoLanguage: String? = null,
) = TitleDetail(
    summary = TitleSummary(
        tmdbId = id,
        type = type,
        name = title ?: name.orEmpty(),
        year = date?.take(4)?.toIntOrNull(),
        posterUrl = posterPath?.let { "$POSTER_BASE_URL$it" },
        backdropUrl = backdropPath?.let { "$BACKDROP_BASE_URL$it" },
        releaseDate = date,
    ),
    overview = overview,
    runtimeMinutes = runtime ?: episodeRunTime.firstOrNull() ?: lastEpisodeToAir?.runtime,
    genres = genres.map { it.name },
    anime = isAnime,
    officialRating = officialRating,
    studio = (networks + productionCompanies).firstOrNull()?.name,
    latestEpisodeDate = lastEpisodeToAir?.airDate,
    backdropUrl = backdropPath?.let { "$BACKDROP_BASE_URL$it" },
    logoUrl = images?.logoPath(preferredLanguage = preferredLogoLanguage)?.let { "$LOGO_BASE_URL$it" },
    imdbId = imdbId,
    // A handful of votes says little, so TMDB's score shows only past that.
    ratings = ratings.copy(tmdbPercent = if (voteCount >= MIN_TMDB_VOTES) (voteAverage * 10).roundToInt() else null),
    similar = recommendations
        ?.toSummaries(endpointType = type)
        .orEmpty()
        .take(MAX_SIMILAR),
    // Season 0 is TMDB's "Specials"; list it last rather than first.
    seasons = seasons.sortedBy { if (it.seasonNumber == 0) Int.MAX_VALUE else it.seasonNumber }
        .map {
            SeasonSummary(
                number = it.seasonNumber,
                name = it.name,
                episodeCount = it.episodeCount,
            )
        },
)

private fun List<EpisodeSummary>.withProgress(progress: Map<Int, EpisodeProgress>) = map { episode ->
    val watched = progress[episode.number] ?: return@map episode
    episode.copy(
        watchedFraction = watched.watchedFraction,
        positionSeconds = watched.positionSeconds,
        lastPlayedAt = watched.lastPlayedAt,
    )
}

/** Seasons other than TMDB's "Specials" (season 0), with at least one episode. */
private fun List<SeasonSummary>.regular() = filter { it.number > 0 && it.episodeCount > 0 }
