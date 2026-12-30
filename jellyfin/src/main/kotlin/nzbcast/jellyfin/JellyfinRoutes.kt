package nzbcast.jellyfin

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.route
import nzbcast.api.NzbCore
import nzbcast.api.redactUri
import nzbcast.jellyfin.browse.BrowseRoutes
import nzbcast.jellyfin.browse.ContinueRoutes
import nzbcast.jellyfin.browse.SuggestionsRoutes
import nzbcast.jellyfin.client.ClientRoutes
import nzbcast.jellyfin.http.JellyfinPath
import nzbcast.jellyfin.http.isServerPath
import nzbcast.jellyfin.http.jellyfinCors
import nzbcast.jellyfin.http.jellyfinRoute
import nzbcast.jellyfin.http.signInRequired
import nzbcast.jellyfin.playback.PlaybackRoutes
import nzbcast.jellyfin.playback.PlaybackSessions
import nzbcast.jellyfin.system.SocketRoutes
import nzbcast.jellyfin.system.SystemRoutes
import nzbcast.jellyfin.userdata.UserDataRoutes

private val logger = KotlinLogging.logger {}

private val IGNORED_UNANSWERED_PATHS = setOf("/favicon.ico", "/robots.txt")

internal fun shouldLogUnanswered(path: String): Boolean =
    !isServerPath(path) && path.lowercase() !in IGNORED_UNANSWERED_PATHS

/**
 * The part of Jellyfin's API that Jellyfin apps such as Swiftfin need, served at both http://<server>:8700 and
 * http://<server>:8700/jellyfin. Requests it does not answer yet are logged, which is how the next piece is chosen.
 */
class JellyfinRoutes internal constructor(
    private val core: NzbCore,
    private val sessions: PlaybackSessions,
    private val system: SystemRoutes,
    private val client: ClientRoutes,
    private val continueWatching: ContinueRoutes,
    private val suggestions: SuggestionsRoutes,
    private val userData: UserDataRoutes,
    private val browse: BrowseRoutes,
    private val playback: PlaybackRoutes,
    private val socket: SocketRoutes,
) {
    fun mount(route: Route) {
        route.mountJellyfin(basePath = "")
        route.jellyfinRoute(JellyfinPath.JELLYFIN_PREFIX) {
            mountJellyfin(basePath = JellyfinPath.JELLYFIN_PREFIX)
        }
    }

    private fun Route.mountJellyfin(basePath: String) {
        jellyfinCors {
            signInRequired(
                core = core,
                hasActiveStream = sessions::hasActiveStream,
            ) {
                system.mount(
                    route = this,
                    basePath = basePath,
                )
                client.mount(this)
                continueWatching.mount(this)
                suggestions.mount(this)
                userData.mount(this)
                browse.mount(this)
                playback.mount(this)
                socket.mount(this)

                if (basePath.isNotEmpty()) unansweredFallback()
            }
            if (basePath.isEmpty()) unansweredFallback()
        }
    }
}

private fun Route.unansweredFallback() {
    route(JellyfinPath.CATCH_ALL) {
        handle {
            if (shouldLogUnanswered(call.request.path())) {
                val method = call.request.httpMethod.value
                logger.warn { "Jellyfin API not answered: $method ${redactUri(call.request.uri)}" }
            }
            call.respond(HttpStatusCode.NotFound)
        }
    }
}
