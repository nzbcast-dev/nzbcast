package nzbcast.jellyfin

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets
import nzbcast.api.NzbCore
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JellyfinRoutesTest {
    @Test
    fun `public endpoints answer at root, under jellyfin prefix, and case-insensitively`() = testJellyfin {
        val paths = listOf(
            "/System/Info/Public",
            "/jellyfin/System/Info/Public",
            "/system/info/public",
            "/JELLYFIN/system/INFO/public",
        )

        for (path in paths) {
            val response = client.get(path)

            assertEquals(
                expected = HttpStatusCode.OK,
                actual = response.status,
                message = "Expected 200 for $path",
            )
            assertTrue(
                actual = "\"ServerName\"" in response.bodyAsText(),
                message = "Expected public system info JSON for $path",
            )
        }
    }

    @Test
    fun `cors headers and options preflight apply to jellyfin paths but not server paths`() = testJellyfin {
        val preflight = client.options("/System/Info/Public") {
            header(
                key = HttpHeaders.Origin,
                value = "https://client.example",
            )
        }
        assertEquals(HttpStatusCode.NoContent, preflight.status)
        assertEquals("*", preflight.headers[HttpHeaders.AccessControlAllowOrigin])

        val jellyfinResponse = client.get("/System/Info/Public")
        assertEquals(HttpStatusCode.OK, jellyfinResponse.status)
        assertEquals("*", jellyfinResponse.headers[HttpHeaders.AccessControlAllowOrigin])

        val serverPreflight = client.options("/health") {
            header(
                key = HttpHeaders.Origin,
                value = "https://client.example",
            )
        }
        assertEquals(HttpStatusCode.MethodNotAllowed, serverPreflight.status)
        assertNull(serverPreflight.headers[HttpHeaders.AccessControlAllowOrigin])

        val serverResponse = client.get("/health")
        assertEquals(HttpStatusCode.OK, serverResponse.status)
        assertEquals("ok", serverResponse.bodyAsText())
        assertNull(serverResponse.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun `protected jellyfin endpoints require auth while server paths stay accessible`() = testJellyfin {
        val unauthenticated = client.get("/Users/Me")
        assertEquals(HttpStatusCode.Unauthorized, unauthenticated.status)

        val prefixedUnauthenticated = client.get("/jellyfin/Users/Me")
        assertEquals(HttpStatusCode.Unauthorized, prefixedUnauthenticated.status)

        val authenticated = client.get("/Users/Me") { signedIn() }
        assertEquals(HttpStatusCode.OK, authenticated.status)

        val serverHealth = client.get("/health")
        assertEquals(HttpStatusCode.OK, serverHealth.status)
    }

    @Test
    fun `unknown jellyfin paths return 404 when signed in and enforce prefix auth without a token`() = testJellyfin {
        assertEquals(HttpStatusCode.NotFound, client.get("/DoesNotExist").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/jellyfin/DoesNotExist").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/DoesNotExist") { signedIn() }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/jellyfin/DoesNotExist") { signedIn() }.status)
    }

    private fun HttpRequestBuilder.signedIn() {
        header(
            key = HttpHeaders.Authorization,
            value = """MediaBrowser Client="Test", Token="valid-token"""",
        )
    }

    private fun testJellyfin(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        val http = HttpClient(MockEngine { respondOk() })
        val koin = koinApplication {
            modules(
                module {
                    single<NzbCore> { FakeCore() }
                    single { http }
                },
                jellyfinModule,
            )
        }.koin
        val routes = koin.get<JellyfinRoutes>()

        application {
            install(WebSockets)
            routing {
                get("/health") { call.respondText("ok") }
                routes.mount(this)
            }
        }

        try {
            block()
        } finally {
            koin.close()
            http.close()
        }
    }
}
