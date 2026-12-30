package nzbcast.jellyfin.client

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import kotlinx.serialization.SerializationException
import nzbcast.api.NzbCore
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.http.JellyfinPath
import nzbcast.jellyfin.http.JellyfinQuery
import nzbcast.jellyfin.http.jellyfinClientKey
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.jellyfinPost
import nzbcast.jellyfin.http.query
import nzbcast.jellyfin.http.receiveJellyfin
import nzbcast.jellyfin.http.receiveOptionalJellyfin
import nzbcast.jellyfin.http.respondJellyfin
import nzbcast.jellyfin.items.JellyfinItem
import nzbcast.jellyfin.items.JellyfinItemPage
import nzbcast.jellyfin.items.LibraryViewItem
import nzbcast.jellyfin.items.libraryViews

private const val QUICK_CONNECT_DISABLED = "false"

/**
 * Client metadata, library view discovery, persisted display preferences, and empty stubs for unused Jellyfin calls.
 */
internal class ClientRoutes(
    private val core: NzbCore,
    private val capabilities: ClientCapabilitiesStore,
) {
    fun mount(route: Route) = with(route) {
        val views = libraryViews(animeLibraryEnabled = core.frontendSettings().animeLibraryEnabled)

        for (prefix in listOf("", JellyfinPath.USERS_PREFIX)) {
            jellyfinGet("$prefix${ClientPath.VIEWS}") { call.respondJellyfin(JellyfinItemPage(views)) }
            jellyfinGet("$prefix${ClientPath.LOCAL_TRAILERS}") { call.respondJellyfin(emptyList<JellyfinItem>()) }
            jellyfinGet("$prefix${ClientPath.SPECIAL_FEATURES}") { call.respondJellyfin(emptyList<JellyfinItem>()) }
            jellyfinGet("$prefix${ClientPath.INTROS}") { call.respondJellyfin(JellyfinItemPage.EMPTY) }
            jellyfinGet("$prefix${ClientPath.ADDITIONAL_PARTS}") { call.respondJellyfin(JellyfinItemPage.EMPTY) }
        }

        jellyfinGet(ClientPath.USER_VIEWS) { call.respondJellyfin(JellyfinItemPage(views)) }
        ClientPath.GROUPING_OPTIONS_PATHS.forEach { path ->
            jellyfinGet(path) { call.respondJellyfin(emptyList<String>()) }
        }
        jellyfinGet(ClientPath.VIRTUAL_FOLDERS) {
            call.respondJellyfin(views.map(LibraryViewItem::toVirtualFolderInfo))
        }

        jellyfinGet(ClientPath.ITEM_COUNTS) { call.respondJellyfin(ItemCounts()) }
        jellyfinGet(ClientPath.THEME_MEDIA) { call.respondJellyfin(ThemeMediaResult()) }
        jellyfinGet(ClientPath.THEME_SONGS) { call.respondJellyfin(JellyfinItemPage.EMPTY) }
        jellyfinGet(ClientPath.THEME_VIDEOS) { call.respondJellyfin(JellyfinItemPage.EMPTY) }

        jellyfinGet(ClientPath.PERSONS) { call.respondJellyfin(JellyfinItemPage.EMPTY) }
        jellyfinGet(ClientPath.STUDIOS) { call.respondJellyfin(JellyfinItemPage.EMPTY) }
        jellyfinGet(ClientPath.YEARS) { call.respondJellyfin(JellyfinItemPage.EMPTY) }
        jellyfinGet(ClientPath.RECOMMENDED_PROGRAMS) { call.respondJellyfin(JellyfinItemPage.EMPTY) }

        jellyfinGet(ClientPath.CULTURES) { call.respondJellyfin(emptyList<String>()) }
        jellyfinGet(ClientPath.LOCALIZATION_OPTIONS) { call.respondJellyfin(emptyList<String>()) }
        jellyfinGet(ClientPath.COUNTRIES) { call.respondJellyfin(emptyList<String>()) }
        jellyfinGet(ClientPath.PARENTAL_RATINGS) { call.respondJellyfin(emptyList<String>()) }

        jellyfinGet(ClientPath.BRANDING_CONFIGURATION) { call.respondJellyfin(BrandingConfiguration()) }
        jellyfinGet(ClientPath.BRANDING_CSS) {
            call.respondText(
                text = "",
                contentType = ContentType.Text.CSS,
            )
        }
        jellyfinGet(ClientPath.BRANDING_CSS_FILE) {
            call.respondText(
                text = "",
                contentType = ContentType.Text.CSS,
            )
        }

        // Known and deliberately absent: answered here so they are not logged as unanswered.
        jellyfinGet(ClientPath.BRANDING_SPLASHSCREEN) { call.respond(HttpStatusCode.NotFound) }
        jellyfinGet(ClientPath.USER_IMAGE) { call.respond(HttpStatusCode.NotFound) }

        jellyfinGet(ClientPath.QUICK_CONNECT_ENABLED) { call.respondText(QUICK_CONNECT_DISABLED) }

        jellyfinPost(ClientPath.CAPABILITIES) {
            call.recordCapabilities()
            call.respond(HttpStatusCode.NoContent)
        }
        jellyfinPost(ClientPath.FULL_CAPABILITIES) {
            call.recordCapabilities()
            call.respond(HttpStatusCode.NoContent)
        }
        jellyfinPost(ClientPath.CLIENT_LOG) { call.respond(HttpStatusCode.NoContent) }

        jellyfinGet(ClientPath.DISPLAY_PREFERENCES) {
            val id = call.parameters[JellyfinPath.PARAM_ID].orEmpty()
            val client = call.query(JellyfinQuery.CLIENT).orEmpty()
            call.respondJellyfin(
                displayPreferences(
                    id = id,
                    client = client,
                ),
            )
        }
        jellyfinPost(ClientPath.DISPLAY_PREFERENCES) {
            val id = call.parameters[JellyfinPath.PARAM_ID].orEmpty()
            val client = call.query(JellyfinQuery.CLIENT).orEmpty()
            saveDisplayPreferences(
                id = id,
                client = client,
                preferences = call.receiveJellyfin(),
            )
            call.respond(HttpStatusCode.NoContent)
        }
    }

    private suspend fun ApplicationCall.recordCapabilities() {
        val clientKey = jellyfinClientKey(
            headers = request.headers,
            query = request.queryParameters,
        ) ?: return
        val parsed = receiveOptionalJellyfin<ClientCapabilitiesRequest>("Sessions/Capabilities") ?: return
        val profile = parsed.deviceProfile?.toClientCapabilities() ?: return
        capabilities.record(
            clientKey = clientKey,
            capabilities = profile,
        )
    }

    internal suspend fun displayPreferences(
        id: String,
        client: String = "",
    ): DisplayPreferences {
        val raw = core.displayPreferences(
            id = id,
            client = client,
        ) ?: return DisplayPreferences(id = id)

        return try {
            JellyfinJson.decodeFromString<DisplayPreferences>(raw).copy(id = id)
        } catch (_: SerializationException) {
            DisplayPreferences(id = id)
        }
    }

    internal suspend fun saveDisplayPreferences(
        id: String,
        client: String = "",
        preferences: DisplayPreferences,
    ) {
        val normalized = preferences.copy(id = id)
        core.saveDisplayPreferences(
            id = id,
            client = client,
            payload = JellyfinJson.encodeToString(normalized),
        )
    }
}
