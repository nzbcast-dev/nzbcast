package nzbcast.jellyfin.browse

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import nzbcast.api.NzbCore
import nzbcast.jellyfin.items.JellyfinItemPage
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.toJellyfinItem
import nzbcast.jellyfin.items.types.BaseItemKind
import nzbcast.jellyfin.title
import nzbcast.jellyfin.titleKey
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.catalog.TrendingList

internal const val DEFAULT_SUGGESTIONS_LIMIT = 6
private const val MAX_SUGGESTION_SEEDS = 4

/** Round-robins elements across this list of lists, taking index 0 from each, then index 1, and so on. */
internal fun <T> List<List<T>>.interleave(): List<T> {
    val maxSize = maxOfOrNull { it.size } ?: return emptyList()
    return buildList {
        for (index in 0 until maxSize) {
            for (list in this@interleave) {
                if (index < list.size) add(list[index])
            }
        }
    }
}

/** Builds a paged set of personalized suggestions enriched with full detail for backdrops and genres. */
internal suspend fun NzbCore.suggestions(
    images: ItemImages,
    types: Set<BaseItemKind> = emptySet(),
    startIndex: Int = 0,
    limit: Int = DEFAULT_SUGGESTIONS_LIMIT,
): JellyfinItemPage {
    if (limit <= 0) return JellyfinItemPage.EMPTY
    val wantsMovies = types.isEmpty() || BaseItemKind.MOVIE in types
    val wantsShows = types.isEmpty() || BaseItemKind.SERIES in types
    if (!wantsMovies && !wantsShows) return JellyfinItemPage.EMPTY

    val candidates = suggestionCandidates(
        wantsMovies = wantsMovies,
        wantsShows = wantsShows,
        needed = startIndex + limit,
    )
    val pageSummaries = candidates.drop(startIndex).take(limit)
    val animeLibraryEnabled = frontendSettings().animeLibraryEnabled
    val items = coroutineScope {
        pageSummaries.map { summary ->
            async {
                title(summary.titleKey())?.toJellyfinItem(
                    images = images,
                    animeLibraryEnabled = animeLibraryEnabled,
                ) ?: summary.toJellyfinItem(images)
            }
        }.awaitAll()
    }

    return JellyfinItemPage(
        items = items,
        totalRecordCount = candidates.size,
        startIndex = startIndex,
    )
}

private suspend fun NzbCore.suggestionCandidates(
    wantsMovies: Boolean,
    wantsShows: Boolean,
    needed: Int,
): List<TitleSummary> {
    fun TitleSummary.matchesType(): Boolean = when (type) {
        MediaType.MOVIE -> wantsMovies
        MediaType.SHOW -> wantsShows
    }

    val watching = continueWatching()
    val favorites = myList()
    val excluded = (watching + favorites).map { it.titleKey() }.toSet()
    val seeds = (watching + favorites).distinctBy { it.titleKey() }.take(MAX_SUGGESTION_SEEDS)

    val seedSimilarLists = coroutineScope {
        seeds.map { seed ->
            async { title(seed.titleKey())?.similar.orEmpty() }
        }.awaitAll()
    }

    val fromSeeds = seedSimilarLists.interleave()
        .filter { it.matchesType() && it.titleKey() !in excluded }
        .distinctBy { it.titleKey() }
    if (fromSeeds.size >= needed) return fromSeeds

    val pickedKeys = excluded + fromSeeds.map { it.titleKey() }

    val wantedLists = buildList {
        if (wantsMovies) add(TrendingList.MOVIES)
        if (wantsShows) add(TrendingList.SHOWS)
    }
    val trendingLists = coroutineScope {
        wantedLists.map { list ->
            async { trending(list).orEmpty() }
        }.awaitAll()
    }

    val fromTrending = trendingLists.interleave()
        .filter { it.titleKey() !in pickedKeys }
        .distinctBy { it.titleKey() }

    return fromSeeds + fromTrending
}
