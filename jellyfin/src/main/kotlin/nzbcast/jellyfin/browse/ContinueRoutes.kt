package nzbcast.jellyfin.browse

import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import nzbcast.api.NzbCore
import nzbcast.jellyfin.http.JellyfinQuery
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.limit
import nzbcast.jellyfin.http.query
import nzbcast.jellyfin.http.respondJellyfin
import nzbcast.jellyfin.itemRef
import nzbcast.jellyfin.items.JellyfinItemPage
import nzbcast.jellyfin.items.images.ItemImages

/**
 * Resume and Next Up, backed by Continue watching progress. Each show there has one episode to play next: one stopped
 * part way goes to Resume, one not yet started to Next Up. Movies stopped part way go to Resume. A show page asks for
 * its own show only.
 */
internal class ContinueRoutes(
    private val core: NzbCore,
    private val images: ItemImages,
) {
    fun mount(route: Route) = with(route) {
        for (path in BrowsePath.RESUME_PATHS) {
            jellyfinGet(path) { call.respondJellyfin(call.nextUp(started = true)) }
        }
        jellyfinGet(BrowsePath.NEXT_UP) { call.respondJellyfin(call.nextUp(started = false)) }
    }

    private suspend fun ApplicationCall.nextUp(started: Boolean): JellyfinItemPage {
        val found = core.continueItems(
            images = images,
            only = (query(JellyfinQuery.SERIES_ID) ?: query(JellyfinQuery.PARENT_ID))?.let(::itemRef),
            started = started,
        )
        return JellyfinItemPage(found.take(limit() ?: found.size))
    }
}
