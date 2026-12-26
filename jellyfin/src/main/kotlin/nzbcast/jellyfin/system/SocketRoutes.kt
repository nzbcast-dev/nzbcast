package nzbcast.jellyfin.system

import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.launch
import nzbcast.api.NzbCore
import nzbcast.jellyfin.http.jellyfinRoute
import java.util.UUID

private const val MESSAGE_FORCE_KEEP_ALIVE = "ForceKeepAlive"
private const val MESSAGE_KEEP_ALIVE = "KeepAlive"
private const val MESSAGE_LIBRARY_CHANGED = "LibraryChanged"
private const val KEEP_ALIVE_INTERVAL_SECONDS = "60"
private const val EMPTY_LIBRARY_CHANGE_DATA =
    """{"ItemsAdded":[],"ItemsRemoved":[],"ItemsUpdated":[],"FoldersAddedTo":[],"FoldersRemovedFrom":[],"CollectionFolders":[]}"""

/**
 * Jellyfin's live connection, which clients keep open for remote control and live updates. Answers keep-alive pings
 * and pushes `LibraryChanged` whenever the catalog refreshes so clients update without restarting.
 */
internal class SocketRoutes(private val core: NzbCore) {
    fun mount(route: Route) = with(route) {
        jellyfinRoute(SystemPath.SOCKET) {
            webSocket {
                send(
                    Frame.Text(
                        message(
                            type = MESSAGE_FORCE_KEEP_ALIVE,
                            data = KEEP_ALIVE_INTERVAL_SECONDS,
                        ),
                    ),
                )
                send(Frame.Text(libraryChangedMessage()))

                val notifications = launch {
                    core.libraryChanges.collect {
                        send(Frame.Text(libraryChangedMessage()))
                    }
                }
                try {
                    for (frame in incoming) {
                        if (frame is Frame.Text && "\"$MESSAGE_KEEP_ALIVE\"" in frame.readText()) {
                            send(Frame.Text(message(type = MESSAGE_KEEP_ALIVE)))
                        }
                    }
                } finally {
                    notifications.cancel()
                }
            }
        }
    }
}

private fun libraryChangedMessage(): String = message(
    type = MESSAGE_LIBRARY_CHANGED,
    data = EMPTY_LIBRARY_CHANGE_DATA,
)

private fun message(
    type: String,
    data: String? = null,
): String {
    val dataField = data?.let { ""","Data":$it""" }.orEmpty()
    return """{"MessageType":"$type"$dataField,"MessageId":"${UUID.randomUUID().toString().replace("-", "")}"}"""
}
