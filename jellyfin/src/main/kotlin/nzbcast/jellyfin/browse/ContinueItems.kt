package nzbcast.jellyfin.browse

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import nzbcast.api.NzbCore
import nzbcast.api.Outcome
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.EpisodeItem
import nzbcast.jellyfin.items.JellyfinItem
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.libraryView
import nzbcast.jellyfin.items.toJellyfinItem
import nzbcast.jellyfin.title
import nzbcast.jellyfin.titleKey
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.playback.PlayTarget

/**
 * What each title in Continue watching plays next, for [only] a show or a view when given: those started when
 * [started] (Resume), the rest otherwise (Next Up, which is for shows only).
 */
internal suspend fun NzbCore.continueItems(
    images: ItemImages,
    only: ItemRef?,
    started: Boolean,
): List<JellyfinItem> = coroutineScope {
    val animeLibraryEnabled = frontendSettings().animeLibraryEnabled
    continueWatching()
        .filter { (val type, val tmdbId) ->
            when (only) {
                null -> type == MediaType.SHOW || started
                is ItemRef.Series -> type == MediaType.SHOW && tmdbId == only.tmdbId
                ItemRef.ShowsView,
                ItemRef.AnimeView -> type == MediaType.SHOW
                ItemRef.MoviesView -> type == MediaType.MOVIE && started
                else -> false
            }
        }
        .map { it.titleKey() }
        .map { key ->
            async {
                val title = title(key) ?: return@async null
                val inLibrary = when (only) {
                    ItemRef.ShowsView,
                    ItemRef.AnimeView -> title.libraryView(animeLibraryEnabled = animeLibraryEnabled).id == only.id()
                    else -> true
                }

                when {
                    !inLibrary -> null
                    key.type == MediaType.SHOW -> nextEpisode(
                        show = title,
                        images = images,
                    )
                    else -> title.toJellyfinItem(
                        images = images,
                        animeLibraryEnabled = animeLibraryEnabled,
                    )
                }
            }
        }
        .awaitAll()
        .filterNotNull()
        .filter { ((it.userData?.playbackPositionTicks ?: 0) > 0) == started }
}

private suspend fun NzbCore.nextEpisode(
    show: TitleDetail,
    images: ItemImages,
): EpisodeItem? {
    (val season, val number = episode) = show.resume?.target as? PlayTarget.Episode ?: return null

    val episodes = episodes(
        tmdbId = show.summary.tmdbId,
        season = season,
    )
    val episode = (episodes as? Outcome.Ok)?.value?.firstOrNull { it.number == number } ?: return null

    return episode.toJellyfinItem(
        show = show,
        images = images,
    )
}
