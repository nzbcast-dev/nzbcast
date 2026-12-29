package nzbcast.jellyfin.system

import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlinx.coroutines.launch
import nzbcast.api.NzbCore
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.http.jellyfinRoute

private const val MESSAGE_FORCE_KEEP_ALIVE = "ForceKeepAlive"
private const val MESSAGE_KEEP_ALIVE = "KeepAlive"
private const val MESSAGE_LIBRARY_CHANGED = "LibraryChanged"
private const val KEEP_ALIVE_INTERVAL_SECONDS = 60

/**
 * Jellyfin's live connection, which clients keep open for remote control and live updates. Answers keep-alive pings
 * and pushes `LibraryChanged` whenever the catalog refreshes so clients update without restarting.
 */
internal class SocketRoutes(private val core: NzbCore) {
    fun mount(route: Route) = with(route) {
        jellyfinRoute(SystemPath.SOCKET) {
            webSocket {
                sendMessage(
                    SocketMessage(
                        messageType = MESSAGE_FORCE_KEEP_ALIVE,
                        data = KEEP_ALIVE_INTERVAL_SECONDS,
                    ),
                )
                sendMessage(libraryChangedMessage())

                val notifications = launch {
                    core.libraryChanges.collect {
                        sendMessage(libraryChangedMessage())
                    }
                }
                try {
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val message = runCatching {
                            JellyfinJson.decodeFromString<InboundSocketMessage>(frame.readText())
                        }.getOrNull()
                        if (message?.messageType == MESSAGE_KEEP_ALIVE) {
                            sendMessage(SocketMessage<Unit>(messageType = MESSAGE_KEEP_ALIVE))
                        }
                    }
                } finally {
                    notifications.cancel()
                }
            }
        }
    }
}

private suspend inline fun <reified T> WebSocketSession.sendMessage(message: SocketMessage<T>) =
    send(Frame.Text(JellyfinJson.encodeToString(message)))

private fun libraryChangedMessage(): SocketMessage<LibraryChangedData> = SocketMessage(
    messageType = MESSAGE_LIBRARY_CHANGED,
    data = LibraryChangedData(),
)
