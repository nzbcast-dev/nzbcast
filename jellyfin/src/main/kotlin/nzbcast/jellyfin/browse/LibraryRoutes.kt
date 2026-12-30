package nzbcast.jellyfin.browse

import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import nzbcast.api.NzbCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.browse.query.itemsQuery
import nzbcast.jellyfin.client.ClientCapabilitiesStore
import nzbcast.jellyfin.client.resolveCapabilities
import nzbcast.jellyfin.http.JellyfinPath
import nzbcast.jellyfin.http.JellyfinQuery
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.limit
import nzbcast.jellyfin.http.query
import nzbcast.jellyfin.http.queryValues
import nzbcast.jellyfin.http.respondJellyfin
import nzbcast.jellyfin.itemRef
import nzbcast.jellyfin.items.EpisodeItem
import nzbcast.jellyfin.items.JellyfinItem
import nzbcast.jellyfin.items.MovieItem
import nzbcast.jellyfin.items.SeasonItem
import nzbcast.jellyfin.items.SeriesItem
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.toChapterInfos
import nzbcast.jellyfin.items.types.BaseItemKind
import nzbcast.jellyfin.playTarget
import nzbcast.jellyfin.playback.PlaybackCoordinator
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TrendingList
import nzbcast.shared.playback.ClientCapabilities

/**
 * Listing and opening items: libraries, filters, latest, one item and its ancestors. Paths come in two forms, with and
 * without `/Users/{userId}`, since clients use both.
 */
internal class LibraryRoutes(
    private val core: NzbCore,
    private val images: ItemImages,
    private val catalog: BrowseCatalog,
    private val titles: TitleLists,
    private val playback: PlaybackCoordinator,
    private val capabilities: ClientCapabilitiesStore,
) {
    fun mount(route: Route) = with(route) {
        for (prefix in listOf("", JellyfinPath.USERS_PREFIX)) {
            jellyfinGet("$prefix${BrowsePath.ITEMS}") {
                val page = itemsPage(
                    query = call.itemsQuery(),
                    core = core,
                    images = images,
                    catalog = catalog,
                    titles = titles,
                ) ?: return@jellyfinGet call.respondUnavailable()

                call.respondJellyfin(page)
            }

            jellyfinGet("$prefix${BrowsePath.LATEST_ITEMS}") {
                val items = latestItems(
                    parent = call.query(JellyfinQuery.PARENT_ID)?.let(::itemRef),
                    types = call.queryValues(JellyfinQuery.INCLUDE_ITEM_TYPES).mapNotNull(BaseItemKind::parse),
                    isPlayedFilter = call.query(JellyfinQuery.IS_PLAYED)?.lowercase()?.toBooleanStrictOrNull(),
                    limit = call.limit() ?: DEFAULT_LATEST_LIMIT,
                )

                call.respondJellyfin(items)
            }

            jellyfinGet("$prefix${BrowsePath.ITEM}") {
                val ref = itemRef(call.parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty())
                    ?: return@jellyfinGet call.respond(HttpStatusCode.NotFound)
                val client = call.resolveCapabilities(capabilities)

                when (val lookup = itemDetail(ref = ref, client = client)) {
                    is ItemLookup.Found -> call.respondJellyfin<JellyfinItem>(lookup.item)
                    ItemLookup.Missing -> call.respond(HttpStatusCode.NotFound)
                    ItemLookup.Unavailable -> call.respondUnavailable()
                }
            }

            jellyfinGet("$prefix${BrowsePath.ANCESTORS}") {
                val ref = itemRef(call.parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty())
                    ?: return@jellyfinGet call.respond(HttpStatusCode.NotFound)

                val chain = catalog.ancestors(ref) ?: return@jellyfinGet call.respondUnavailable()

                call.respondJellyfin(chain)
            }
        }
    }

    internal suspend fun latestItems(
        parent: ItemRef? = null,
        types: List<BaseItemKind> = emptyList(),
        isPlayedFilter: Boolean? = null,
        limit: Int = DEFAULT_LATEST_LIMIT,
    ): List<JellyfinItem> {
        val latest = latestTitles(
            parent = parent,
            types = types,
        )
        val hidePlayed = core.playbackPreferences().hidePlayedInLatest
        val played = isPlayedFilter ?: if (hidePlayed) false else null
        val selected = if (played == null) {
            latest.take(limit)
        } else {
            filterLatestByPlayed(
                items = latest,
                onlyPlayed = played,
                limit = limit,
            )
        }

        return catalog.withFavorites(selected)
    }

    private suspend fun latestTitles(
        parent: ItemRef?,
        types: List<BaseItemKind>,
    ): List<JellyfinItem> {
        val animeLibraryEnabled = core.frontendSettings().animeLibraryEnabled
        return when (parent) {
            ItemRef.MoviesView -> catalog.trending(TrendingList.MOVIES)
            ItemRef.ShowsView -> if (animeLibraryEnabled) {
                catalog.trending(TrendingList.SHOWS)
            } else {
                interleave(
                    first = catalog.trending(TrendingList.SHOWS),
                    second = catalog.trending(TrendingList.ANIME),
                )
            }
            ItemRef.AnimeView -> catalog.trending(TrendingList.ANIME)
            null -> when (types) {
                listOf(BaseItemKind.MOVIE) -> catalog.trending(TrendingList.MOVIES)
                listOf(BaseItemKind.SERIES) -> interleave(
                    first = catalog.trending(TrendingList.SHOWS),
                    second = catalog.trending(TrendingList.ANIME),
                )
                else -> listOf(TrendingList.SHOWS, TrendingList.MOVIES, TrendingList.ANIME)
                    .flatMap { catalog.trending(it) }
            }
            else -> emptyList()
        }
    }

    internal suspend fun itemDetail(
        ref: ItemRef,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): ItemLookup = when (val lookup = catalog.item(ref)) {
        is ItemLookup.Found -> {
            // A season with no episodes is not listed, so it does not open either.
            if ((lookup.item as? SeasonItem)?.childCount == 0) {
                ItemLookup.Missing
            } else {
                ItemLookup.Found(
                    lookup.item.withPlaybackData(
                        ref = ref,
                        client = client,
                    ),
                )
            }
        }
        ItemLookup.Missing -> ItemLookup.Missing
        ItemLookup.Unavailable -> ItemLookup.Unavailable
    }

    private suspend fun filterLatestByPlayed(
        items: List<JellyfinItem>,
        onlyPlayed: Boolean,
        limit: Int,
    ): List<JellyfinItem> {
        if (limit <= 0 || items.isEmpty()) return emptyList()

        val watchedMovies = if (items.any { it is MovieItem }) {
            core.watchedTitleIds(MediaType.MOVIE)
        } else {
            emptySet()
        }
        val showsWithWatchedEpisodes = if (items.any { it is SeriesItem }) {
            core.watchedTitleIds(MediaType.SHOW)
        } else {
            emptySet()
        }

        val kept = ArrayList<JellyfinItem>(minOf(limit, items.size))
        for (item in items) {
            if (kept.size >= limit) break
            val played = when (item) {
                is MovieItem -> (itemRef(item.id) as? ItemRef.Movie)?.tmdbId in watchedMovies
                is SeriesItem -> {
                    val showId = (itemRef(item.id) as? ItemRef.Series)?.tmdbId
                    showId != null &&
                        showId in showsWithWatchedEpisodes &&
                        catalog.withDetails(listOf(item)).firstOrNull()?.userData?.played == true
                }
                else -> false
            }
            if (played == onlyPlayed) kept += item
        }
        return kept
    }

    private suspend fun JellyfinItem.withPlaybackData(
        ref: ItemRef,
        client: ClientCapabilities,
    ): JellyfinItem {
        val target = ref.playTarget() ?: return this
        val chapters = playback.probedChapters(target).toChapterInfos().ifEmpty { null }
        return when (this) {
            is EpisodeItem -> copy(
                mediaSources = playback.availableSources(
                    itemId = id,
                    target = target,
                    runTimeTicks = runTimeTicks,
                    client = client,
                ) ?: mediaSources,
                chapters = chapters,
            )
            is MovieItem -> copy(
                mediaSources = playback.availableSources(
                    itemId = id,
                    target = target,
                    runTimeTicks = runTimeTicks,
                    client = client,
                ) ?: mediaSources,
                chapters = chapters,
            )
            else -> this
        }
    }
}

private const val DEFAULT_LATEST_LIMIT = 16

private fun <T> interleave(
    first: List<T>,
    second: List<T>,
): List<T> = buildList(first.size + second.size) {
    val max = maxOf(first.size, second.size)
    for (index in 0 until max) {
        first.getOrNull(index)?.let(::add)
        second.getOrNull(index)?.let(::add)
    }
}
