package nzbcast.jellyfin.client

import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.browse.query.ItemSortBy
import nzbcast.jellyfin.browse.query.SortOrder
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.http.JellyfinPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientRoutesTest {
    @Test
    fun `display preferences return defaults when nothing is saved`() = runTest {
        val routes = ClientRoutes(
            core = FakeCore(),
            capabilities = ClientCapabilitiesStore(),
        )

        val prefs = routes.displayPreferences(
            id = "usersettings",
            client = "Swiftfin",
        )

        assertEquals(
            expected = "usersettings",
            actual = prefs.id,
        )
        assertEquals(
            expected = ItemSortBy.SORT_NAME.apiName,
            actual = prefs.sortBy,
        )
        assertTrue(prefs.customPrefs.isEmpty())
    }

    @Test
    fun `display preferences persist per id and client without clobbering other clients`() = runTest {
        val core = FakeCore()
        val routes = ClientRoutes(
            core = core,
            capabilities = ClientCapabilitiesStore(),
        )

        routes.saveDisplayPreferences(
            id = "usersettings",
            client = "Swiftfin",
            preferences = DisplayPreferences(
                id = "",
                sortBy = ItemSortBy.DATE_CREATED.apiName,
                sortOrder = SortOrder.DESCENDING,
                showBackdrop = false,
                customPrefs = mapOf("theme" to "dark"),
            ),
        )
        routes.saveDisplayPreferences(
            id = "usersettings",
            client = "Findroid",
            preferences = DisplayPreferences(
                id = "ignored",
                customPrefs = mapOf("theme" to "light"),
            ),
        )

        val swiftfin = routes.displayPreferences(
            id = "usersettings",
            client = "swiftfin",
        )
        val findroid = routes.displayPreferences(
            id = "usersettings",
            client = "Findroid",
        )

        assertEquals(
            expected = "usersettings",
            actual = swiftfin.id,
        )
        assertEquals(
            expected = ItemSortBy.DATE_CREATED.apiName,
            actual = swiftfin.sortBy,
        )
        assertEquals(
            expected = SortOrder.DESCENDING,
            actual = swiftfin.sortOrder,
        )
        assertFalse(swiftfin.showBackdrop)
        assertEquals(
            expected = mapOf("theme" to "dark"),
            actual = swiftfin.customPrefs,
        )
        assertEquals(
            expected = mapOf("theme" to "light"),
            actual = findroid.customPrefs,
        )
    }

    @Test
    fun `corrupt stored display preferences fall back to defaults`() = runTest {
        val core = FakeCore().apply {
            displayPreferencesByKey["usersettings" to "emby"] = "{not valid json"
        }
        val routes = ClientRoutes(
            core = core,
            capabilities = ClientCapabilitiesStore(),
        )

        val prefs = routes.displayPreferences(
            id = "usersettings",
            client = "emby",
        )

        assertEquals(
            expected = DisplayPreferences(id = "usersettings"),
            actual = prefs,
        )
    }

    @Test
    fun `display preferences decode Jellyfin payloads with null SortBy, null CustomPrefs values, and ViewType`() =
        runTest {
            val core = FakeCore()
            val routes = ClientRoutes(
                core = core,
                capabilities = ClientCapabilitiesStore(),
            )
            val incoming = JellyfinJson.decodeFromString<DisplayPreferences>(
                """
                {
                    "Id": null,
                    "ViewType": "Poster",
                    "IndexBy": "None",
                    "Client": "emby",
                    "SortBy": null,
                    "CustomPrefs": {
                        "chromecastVersion": "stable",
                        "clearedKey": null
                    }
                }
                """.trimIndent(),
            )

            assertNull(incoming.sortBy)

            routes.saveDisplayPreferences(
                id = "usersettings",
                client = "emby",
                preferences = incoming,
            )

            val loaded = routes.displayPreferences(
                id = "usersettings",
                client = "emby",
            )
            assertEquals(
                expected = "usersettings",
                actual = loaded.id,
            )
            assertEquals(
                expected = "Poster",
                actual = loaded.viewType,
            )
            assertEquals(
                expected = "None",
                actual = loaded.indexBy,
            )
            assertEquals(
                expected = "emby",
                actual = loaded.client,
            )
            assertEquals(
                expected = ItemSortBy.SORT_NAME.apiName,
                actual = loaded.sortBy,
            )
            assertEquals(
                expected = mapOf(
                    "chromecastVersion" to "stable",
                    "clearedKey" to null,
                ),
                actual = loaded.customPrefs,
            )
        }

    @Test
    fun `user image and splashscreen answer 404 instead of reaching the fallback`() = testApplication {
        val routes = ClientRoutes(
            core = FakeCore(),
            capabilities = ClientCapabilitiesStore(),
        )

        application {
            routing {
                routes.mount(this)
                route(JellyfinPath.CATCH_ALL) {
                    handle { call.respond(HttpStatusCode.NotImplemented) }
                }
            }
        }

        val paths = listOf(
            "/UserImage",
            "/UserImage?userId=abc",
            "/userimage",
            "/Branding/Splashscreen",
            "/branding/splashscreen",
        )
        for (path in paths) {
            assertEquals(
                expected = HttpStatusCode.NotFound,
                actual = client.get(path).status,
                message = "Expected 404 for $path",
            )
        }

        assertEquals(
            expected = HttpStatusCode.NotImplemented,
            actual = client.get("/DoesNotExist").status,
        )
    }
}
