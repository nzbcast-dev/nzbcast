package nzbcast.jellyfin.browse

import io.ktor.server.routing.Route
import nzbcast.api.NzbCore
import nzbcast.jellyfin.http.JellyfinQuery
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.limit
import nzbcast.jellyfin.http.queryValues
import nzbcast.jellyfin.http.respondJellyfin
import nzbcast.jellyfin.http.startIndex
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.types.BaseItemKind

private const val MAX_SUGGESTIONS_LIMIT = 20

/**
 * Suggestions for the client's home carousel: TMDB recommendations from the viewer's recent Continue watching and My
 * List titles, filled in with interleaved trending movies and shows. Each returned item is loaded in full so clients
 * get backdrop art and genres.
 */
internal class SuggestionsRoutes(
    private val core: NzbCore,
    private val images: ItemImages,
) {
    fun mount(route: Route) = with(route) {
        for (path in BrowsePath.SUGGESTION_PATHS) {
            jellyfinGet(path) {
                val types = call.queryValues(JellyfinQuery.TYPE).mapNotNull(BaseItemKind::parse).toSet()
                val startIndex = call.startIndex()
                val limit = (call.limit() ?: DEFAULT_SUGGESTIONS_LIMIT).coerceAtMost(MAX_SUGGESTIONS_LIMIT)

                call.respondJellyfin(
                    core.suggestions(
                        images = images,
                        types = types,
                        startIndex = startIndex,
                        limit = limit,
                    ),
                )
            }
        }
    }
}
