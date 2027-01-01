package nzbcast.app

import io.ktor.server.routing.application
import nzbcast.jellyfin.JellyfinRoutes
import nzbcast.jellyfin.jellyfinModule
import nzbcast.server.playback.FFPROBE
import nzbcast.server.runNzbcast
import org.koin.ktor.ext.getKoin

/**
 * Runs the NzbCast server with Jellyfin's API at / (and /jellyfin), for Jellyfin apps, and blocks until it stops.
 * [ffprobeCommand] and [onStarted] are those of [runNzbcast].
 */
fun runJellyfinServer(
    ffprobeCommand: String = FFPROBE,
    onStarted: () -> Unit = {},
) = runNzbcast(
    ffprobeCommand = ffprobeCommand,
    onStarted = onStarted,
    frontendModules = listOf(jellyfinModule),
) {
    application.getKoin().get<JellyfinRoutes>().mount(this)
}
