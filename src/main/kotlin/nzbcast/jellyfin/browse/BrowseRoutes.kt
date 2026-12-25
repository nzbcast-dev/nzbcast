package nzbcast.jellyfin.browse

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import nzbcast.api.NzbCore
import nzbcast.jellyfin.browse.search.searchRoutes
import nzbcast.jellyfin.items.images.ItemImages

/** Browsing shows and movies: libraries, genres, search, seasons, episodes, similar titles and pictures. */
internal fun Route.browseRoutes(
    core: NzbCore,
    images: ItemImages,
    catalog: BrowseCatalog,
    imageFetcher: ImageFetcher,
) {
    libraryRoutes(
        core = core,
        images = images,
        catalog = catalog,
    )
    genreRoutes(core)
    searchRoutes(
        core = core,
        images = images,
    )
    showRoutes(catalog)
    similarRoutes(
        images = images,
        catalog = catalog,
    )
    imageRoutes(
        core = core,
        catalog = catalog,
        images = images,
        imageFetcher = imageFetcher,
    )
}

/** The answer when TMDB cannot be reached. */
internal suspend fun ApplicationCall.respondUnavailable() = respond(HttpStatusCode.ServiceUnavailable)
