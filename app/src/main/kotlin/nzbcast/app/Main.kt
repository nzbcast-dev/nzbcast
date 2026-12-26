package nzbcast.app

import nzbcast.jellyfin.jellyfinApiRoutes
import nzbcast.jellyfin.jellyfinModule
import nzbcast.server.runNzbcast

/** The NzbCast server with Jellyfin's API at / (and /jellyfin), for Jellyfin apps. */
fun main() = runNzbcast(
    frontendModules = listOf(jellyfinModule),
) {
    jellyfinApiRoutes()
}
