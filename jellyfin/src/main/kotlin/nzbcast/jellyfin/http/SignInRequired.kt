package nzbcast.jellyfin.http

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.Headers
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import nzbcast.api.NzbCore
import nzbcast.jellyfin.itemRef
import nzbcast.jellyfin.playTarget
import nzbcast.shared.playback.PlayTarget

private val logger = KotlinLogging.logger {}

// What a client needs before it has signed in: finding the server, its users and branding, and signing in. Images
// too, which clients load without a token, as Jellyfin serves them; and the socket, which carries only keep-alives.
private val PUBLIC_PATH = Regex(
    """(?i)^(?:/jellyfin)?/(System/Info/Public|System/Ping|Users/Public|Users/AuthenticateByName|""" +
        """Branding/.*|QuickConnect/Enabled|Items/[^/]+/Images(/.*)?|Users/[^/]+/Images(/.*)?|""" +
        """UserImage|socket)$""",
)

private val VIDEO_STREAM_PATH = Regex("""(?i)^(?:/jellyfin)?/Videos/([^/]+)/(?:stream|original)[^/]*$""")

internal fun isPublicPath(path: String) = PUBLIC_PATH.matches(path)

/** True when [path] is a video stream whose `MediaSourceId` names the active stream for that item. */
internal fun hasActiveStreamAccess(
    path: String,
    query: Parameters,
    hasActiveStream: (PlayTarget, String) -> Boolean,
): Boolean {
    val itemId = VIDEO_STREAM_PATH.matchEntire(path)?.groupValues?.get(1) ?: return false
    val target = itemRef(itemId)?.playTarget() ?: return false
    val sourceId = query.firstIgnoreCase(JellyfinQuery.MEDIA_SOURCE_ID) ?: return false
    return hasActiveStream(
        target,
        sourceId,
    )
}

private fun Parameters.firstIgnoreCase(name: String): String? = entries()
    .firstOrNull { [key, _] ->
        key.equals(
            other = name,
            ignoreCase = true,
        )
    }
    ?.value
    ?.firstOrNull()

/**
 * Answers 401 to requests under [build] without a token from signing in, and to all of them until the server has a
 * password. Uses a transparent selector so mounting at root leaves the server's own routes untouched.
 */
internal fun Route.signInRequired(
    core: NzbCore,
    hasActiveStream: (PlayTarget, String) -> Boolean = { _, _ -> false },
    build: Route.() -> Unit,
): Route {
    val gated = createChild(SignInRequiredSelector)
    gated.install(
        createRouteScopedPlugin("SignInRequired") {
            onCall { call ->
                if (call.request.httpMethod == HttpMethod.Options) return@onCall
                if (isPublicPath(call.request.path())) return@onCall

                val token = jellyfinToken(
                    headers = call.request.headers,
                    query = call.request.queryParameters,
                )
                if (core.isSignedIn(token)) return@onCall

                if (
                    hasActiveStreamAccess(
                        path = call.request.path(),
                        query = call.request.queryParameters,
                        hasActiveStream = hasActiveStream,
                    )
                ) {
                    return@onCall
                }

                val reason = if (token == null) "no token" else "a token from an old sign-in"
                logger.warn {
                    "Jellyfin request refused, $reason: ${call.request.httpMethod.value} ${call.request.path()}"
                }
                call.respond(HttpStatusCode.Unauthorized)
            }
        },
    )

    gated.build()
    return gated
}

private object SignInRequiredSelector : RouteSelector() {
    override suspend fun evaluate(
        context: RoutingResolveContext,
        segmentIndex: Int,
    ): RouteSelectorEvaluation = RouteSelectorEvaluation.Transparent

    override fun toString() = "(sign-in required)"
}

/**
 * The access token a Jellyfin client sends: in its `Authorization: MediaBrowser ... Token="..."` header (or the older
 * X-Emby-Authorization), an X-Emby-Token or X-MediaBrowser-Token header, or an api_key or ApiKey query parameter, as
 * on video URLs.
 */
internal fun jellyfinToken(
    headers: Headers,
    query: Parameters,
): String? {
    listOf(JellyfinHeader.AUTHORIZATION, JellyfinHeader.EMBY_AUTHORIZATION).forEach { name ->
        headers[name]?.let {
            mediaBrowserField(
                header = it,
                name = JellyfinHeader.TOKEN_FIELD,
            )
        }?.let { return it }
    }

    listOf(JellyfinHeader.EMBY_TOKEN, JellyfinHeader.MEDIA_BROWSER_TOKEN).forEach { name ->
        headers[name]?.let { return it }
    }

    val keyNames = setOf(JellyfinQuery.API_KEY, JellyfinQuery.API_KEY_ALT)
    return query.entries()
        .firstOrNull { [name, _] -> name.lowercase() in keyNames }
        ?.value
        ?.firstOrNull()
}

/**
 * Stable per-device key for caching client capabilities: the `DeviceId` from `Authorization` / `X-Emby-Authorization`
 * or the `DeviceId` query parameter. Returns null when absent rather than falling back to the shared password token.
 */
internal fun jellyfinClientKey(
    headers: Headers,
    query: Parameters,
): String? {
    listOf(JellyfinHeader.AUTHORIZATION, JellyfinHeader.EMBY_AUTHORIZATION).forEach { name ->
        headers[name]
            ?.let {
                mediaBrowserField(
                    header = it,
                    name = JellyfinHeader.DEVICE_ID_FIELD,
                )
            }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
    }

    return query.firstIgnoreCase(JellyfinQuery.DEVICE_ID)?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * A field of an `Authorization: MediaBrowser ...` header, such as Token or DeviceId. Clients quote the values
 * (`Token="abc"`) or not (Swiftfin 1.7: `Token=abc`), and Jellyfin reads the names in any case.
 */
internal fun mediaBrowserField(
    header: String,
    name: String,
): String? {
    val field = Regex("""(?i)(?:^|[\s,])${Regex.escape(name)}=(?:"([^"]*)"|([^,\s]*))""").find(header) ?: return null
    return field.groupValues[1].ifEmpty { field.groupValues[2] }
}
