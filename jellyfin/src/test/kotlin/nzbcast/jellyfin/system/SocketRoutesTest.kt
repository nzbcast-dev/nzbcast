package nzbcast.jellyfin.system

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nzbcast.jellyfin.FakeCore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SocketRoutesTest {
    @Test
    fun `sends initial keep-alive and library-changed frames, answers keep-alive JSON, and pushes library changes`() =
        testApplication {
            val core = FakeCore()
            application {
                install(io.ktor.server.websocket.WebSockets)
                routing {
                    SocketRoutes(core).mount(this)
                }
            }

            val wsClient = createClient { install(WebSockets) }
            wsClient.webSocket("/socket") {
                val forceKeepAlive = Json.parseToJsonElement((incoming.receive() as Frame.Text).readText()).jsonObject
                assertEquals("ForceKeepAlive", forceKeepAlive["MessageType"]?.jsonPrimitive?.content)
                assertEquals(60, forceKeepAlive["Data"]?.jsonPrimitive?.int)
                assertEquals(32, forceKeepAlive["MessageId"]?.jsonPrimitive?.content?.length)

                val initialLibrary = Json.parseToJsonElement((incoming.receive() as Frame.Text).readText()).jsonObject
                assertEquals("LibraryChanged", initialLibrary["MessageType"]?.jsonPrimitive?.content)
                val data = initialLibrary["Data"]!!.jsonObject
                assertTrue(data["ItemsAdded"]!!.jsonArray.isEmpty())
                assertTrue(data["CollectionFolders"]!!.jsonArray.isEmpty())

                // Invalid JSON and unrelated message types mentioning "KeepAlive" in Data must be ignored.
                send(Frame.Text("not json"))
                send(Frame.Text("""{"MessageType":"SessionsStart","Data":"KeepAlive"}"""))
                send(Frame.Text("""{"MessageType":"KeepAlive"}"""))

                val keepAliveReply = Json.parseToJsonElement((incoming.receive() as Frame.Text).readText()).jsonObject
                assertEquals("KeepAlive", keepAliveReply["MessageType"]?.jsonPrimitive?.content)
                assertFalse("Data" in keepAliveReply)

                core.libraryChangeEvents.subscriptionCount.first { it > 0 }
                core.libraryChangeEvents.tryEmit(Unit)
                val pushedLibrary = Json.parseToJsonElement((incoming.receive() as Frame.Text).readText()).jsonObject
                assertEquals("LibraryChanged", pushedLibrary["MessageType"]?.jsonPrimitive?.content)
            }
        }
}
