package nzbcast.jellyfin.browse

import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import nzbcast.api.NzbCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.browse.query.itemsQuery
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
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.toChapterInfos
import nzbcast.jellyfin.items.types.BaseItemKind
import nzbcast.jellyfin.playTarget
import nzbcast.jellyfin.playback.PlaybackCoordinator
import nzbcast.shared.catalog.TrendingList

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
                val parent = call.query(JellyfinQuery.PARENT_ID)?.let(::itemRef)
                val types = call.queryValues(JellyfinQuery.INCLUDE_ITEM_TYPES).mapNotNull(BaseItemKind::parse)

                val animeLibraryEnabled = core.frontendSettings().animeLibraryEnabled
                val latest = when (parent) {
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

                call.respondJellyfin(catalog.withFavorites(latest.take(call.limit() ?: 16)))
            }

            jellyfinGet("$prefix${BrowsePath.ITEM}") {
                val ref = itemRef(call.parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty())
                    ?: return@jellyfinGet call.respond(HttpStatusCode.NotFound)

                when (val lookup = itemDetail(ref)) {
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

    internal suspend fun itemDetail(ref: ItemRef): ItemLookup = when (val lookup = catalog.item(ref)) {
        is ItemLookup.Found -> {
            // A season with no episodes is not listed, so it does not open either.
            if ((lookup.item as? SeasonItem)?.childCount == 0) {
                ItemLookup.Missing
            } else {
                ItemLookup.Found(lookup.item.withPlaybackData(ref))
            }
        }
        ItemLookup.Missing -> ItemLookup.Missing
        ItemLookup.Unavailable -> ItemLookup.Unavailable
    }

    private suspend fun JellyfinItem.withPlaybackData(ref: ItemRef): JellyfinItem {
        val target = ref.playTarget() ?: return this
        val chapters = playback.probedChapters(target).toChapterInfos().ifEmpty { null }
        return when (this) {
            is EpisodeItem -> copy(
                mediaSources = playback.availableSources(
                    itemId = id,
                    target = target,
                    runTimeTicks = runTimeTicks,
                ) ?: mediaSources,
                chapters = chapters,
            )
            is MovieItem -> copy(
                mediaSources = playback.availableSources(
                    itemId = id,
                    target = target,
                    runTimeTicks = runTimeTicks,
                ) ?: mediaSources,
                chapters = chapters,
            )
            else -> this
        }
    }
}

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
