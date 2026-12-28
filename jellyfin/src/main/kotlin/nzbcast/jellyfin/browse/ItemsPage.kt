package nzbcast.jellyfin.browse

import nzbcast.api.NzbCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.browse.query.ItemFilter
import nzbcast.jellyfin.browse.query.ItemsQuery
import nzbcast.jellyfin.browse.query.applyItemQuery
import nzbcast.jellyfin.items.JellyfinItemPage
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.page
import nzbcast.jellyfin.items.types.BaseItemKind

/** The page of items [query] asks for; null when TMDB cannot be reached. */
internal suspend fun itemsPage(
    query: ItemsQuery,
    core: NzbCore,
    images: ItemImages,
    catalog: BrowseCatalog,
    titles: TitleLists = TitleLists(
        core = core,
        images = images,
    ),
): JellyfinItemPage? {
    val parent = query.parent

    val found = when {
        query.ids.isNotEmpty() -> catalog.items(query.ids).filter { query.wants(it.kind) }
        ItemFilter.IS_RESUMABLE in query.filters -> core.continueItems(
            images = images,
            only = parent,
            started = true,
        ).filter { query.wants(it.kind) }
        query.wantsFavorites -> catalog.favorites(query)
        query.searchTerm != null || query.wantsGenre -> {
            query.titleOrder?.let { order ->
                val page = titles.page(
                    query = query,
                    order = order,
                ) ?: return null

                return page.copy(items = catalog.withFavorites(page.items))
            }

            titles.top(query) ?: return null
        }
        query.wantsRecentlyAddedRow -> return JellyfinItemPage.EMPTY
        parent == null ||
            parent == ItemRef.ShowsView ||
            parent == ItemRef.MoviesView ||
            parent == ItemRef.AnimeView ->
            query.trendingLists(animeLibraryEnabled = core.frontendSettings().animeLibraryEnabled)
                .flatMap { catalog.trending(it) }
        parent is ItemRef.Series && BaseItemKind.EPISODE in query.types -> {
            if (query.wantsPlainEpisodes) {
                return catalog.episodePage(
                    tmdbId = parent.tmdbId,
                    startIndex = query.startIndex,
                    limit = query.limit,
                )
            }

            catalog.episodes(
                tmdbId = parent.tmdbId,
                seasons = null,
            ) ?: return null
        }
        parent is ItemRef.Series -> catalog.seasons(parent.tmdbId) ?: return null
        parent is ItemRef.Season -> catalog.episodes(
            tmdbId = parent.tmdbId,
            seasons = listOf(parent.season),
        ) ?: return null
        else -> emptyList()
    }

    val listed = if (query.wantsDetails) catalog.withDetails(found) else found
    val filtered = catalog.withFavorites(listed).applyItemQuery(
        excludeTypes = query.excludeTypes,
        excludeIds = query.excludeIds,
        isPlayed = query.isPlayed,
        filters = query.filters,
        nameStartsWith = query.nameStartsWith,
        nameLessThan = query.nameLessThan,
        sortBy = query.sortBy,
        sortOrder = query.sortOrder,
    )

    return filtered.page(
        startIndex = query.startIndex,
        limit = query.limit,
    )
}
