package nzbcast.app

import io.ktor.server.routing.application
import nzbcast.jellyfin.JellyfinRoutes
import nzbcast.jellyfin.jellyfinModule
import nzbcast.server.runNzbcast
import org.koin.ktor.ext.getKoin

/** The NzbCast server with Jellyfin's API at / (and /jellyfin), for Jellyfin apps. */
fun main() = runNzbcast(
    frontendModules = listOf(jellyfinModule),
) {
    application.getKoin().get<JellyfinRoutes>().mount(this)
}
