package nzbcast.jellyfin.browse

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import nzbcast.jellyfin.browse.genres.GenreRoutes
import nzbcast.jellyfin.browse.images.ImageRoutes
import nzbcast.jellyfin.browse.search.SearchRoutes

/** Browsing shows and movies: libraries, genres, search, seasons, episodes, similar titles and pictures. */
internal class BrowseRoutes(
    private val library: LibraryRoutes,
    private val genres: GenreRoutes,
    private val search: SearchRoutes,
    private val shows: ShowRoutes,
    private val similar: SimilarRoutes,
    private val images: ImageRoutes,
) {
    fun mount(route: Route) {
        library.mount(route)
        genres.mount(route)
        search.mount(route)
        shows.mount(route)
        similar.mount(route)
        images.mount(route)
    }
}

/** The answer when TMDB cannot be reached. */
internal suspend fun ApplicationCall.respondUnavailable() = respond(HttpStatusCode.ServiceUnavailable)
