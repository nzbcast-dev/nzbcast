package nzbcast.jellyfin.system

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import kotlinx.serialization.SerializationException
import nzbcast.api.NzbCore
import nzbcast.jellyfin.JellyfinServer
import nzbcast.jellyfin.http.JellyfinHeader
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.http.JellyfinPath
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.jellyfinPost
import nzbcast.jellyfin.http.mediaBrowserField
import nzbcast.jellyfin.http.receiveJellyfin
import nzbcast.jellyfin.http.respondJellyfin
import nzbcast.jellyfin.system.auth.AuthenticateUserByName
import nzbcast.jellyfin.system.auth.AuthenticationResult
import nzbcast.jellyfin.system.auth.SessionInfoDto
import nzbcast.jellyfin.system.user.UserConfiguration
import nzbcast.jellyfin.system.user.UserDto
import nzbcast.jellyfin.system.user.toPlaybackPreferences
import nzbcast.jellyfin.system.user.withPlaybackPreferences

private val logger = KotlinLogging.logger {}
private const val DEFAULT_DEVICE_ID = "nzbcast"

/**
 * Finding the server, inspecting sessions and signing in. Any name signs in as the one user, with the server's
 * password. Until the password is set on the server's settings page, signing in is refused.
 */
internal class SystemRoutes(private val core: NzbCore) {
    fun mount(
        route: Route,
        basePath: String = "",
    ) = with(route) {
        jellyfinGet(SystemPath.PUBLIC_SYSTEM_INFO) {
            call.respondJellyfin(
                PublicSystemInfo(
                    localAddress = call.jellyfinAddress(basePath),
                    serverName = core.frontendSettings().serverName,
                ),
            )
        }
        jellyfinGet(SystemPath.SYSTEM_INFO) {
            call.respondJellyfin(
                SystemInfo(
                    localAddress = call.jellyfinAddress(basePath),
                    serverName = core.frontendSettings().serverName,
                ),
            )
        }
        jellyfinGet(SystemPath.SYSTEM_ENDPOINT) { call.respondJellyfin(EndpointInfo()) }
        jellyfinGet(SystemPath.SYSTEM_PING) { call.respondText("\"${JellyfinServer.PRODUCT_NAME}\"") }

        jellyfinGet(SystemPath.SESSIONS) { call.respondJellyfin(listOf(SessionInfoDto(id = call.deviceId()))) }
        jellyfinPost(SystemPath.LOGOUT) { call.respond(HttpStatusCode.NoContent) }

        jellyfinGet(SystemPath.PUBLIC_USERS) { call.respondJellyfin(listOf(user())) }
        jellyfinPost(SystemPath.AUTHENTICATE_BY_NAME) {
            val password = call.receiveJellyfin<AuthenticateUserByName>().pw.orEmpty()
            val token = core.signIn(password)

            if (token == null) {
                // The length only, never the password, so a client sending something else shows in the log.
                logger.warn { "Jellyfin sign-in refused: wrong password, ${password.length} characters" }
                return@jellyfinPost call.respond(HttpStatusCode.Unauthorized)
            }

            call.respondJellyfin(
                AuthenticationResult(
                    user = user(),
                    sessionInfo = SessionInfoDto(id = call.deviceId()),
                    accessToken = token,
                ),
            )
        }

        jellyfinGet(SystemPath.CURRENT_USER) { call.respondJellyfin(user()) }
        jellyfinGet(JellyfinPath.USERS_PREFIX) { call.respondJellyfin(user()) }
        jellyfinPost(SystemPath.USER_CONFIGURATION) {
            updateConfiguration(call.receiveJellyfin())
            call.respond(HttpStatusCode.NoContent)
        }
        jellyfinPost(SystemPath.USER_CONFIGURATION_BY_ID) {
            updateConfiguration(call.receiveJellyfin())
            call.respond(HttpStatusCode.NoContent)
        }
    }

    internal suspend fun updateConfiguration(configuration: UserConfiguration) {
        core.saveUserConfiguration(JellyfinJson.encodeToString(configuration))
        core.updatePlaybackPreferences(configuration.toPlaybackPreferences())
    }

    internal suspend fun user(): UserDto {
        val stored = core.userConfiguration()?.let { raw ->
            try {
                JellyfinJson.decodeFromString<UserConfiguration>(raw)
            } catch (_: SerializationException) {
                null
            }
        } ?: UserConfiguration()

        return UserDto(
            serverName = core.frontendSettings().serverName,
            hasPassword = true,
            hasConfiguredPassword = true,
            configuration = stored.withPlaybackPreferences(core.playbackPreferences()),
        )
    }
}

/** The address clients reach this API at, as they asked for it. */
internal fun ApplicationCall.jellyfinAddress(basePath: String = ""): String =
    "http://${request.headers[HttpHeaders.Host].orEmpty()}$basePath"

/** The DeviceId in the client's `Authorization: MediaBrowser ...` header, which names its session. */
private fun ApplicationCall.deviceId(): String =
    request.headers[HttpHeaders.Authorization]
        ?.let {
            mediaBrowserField(
                header = it,
                name = JellyfinHeader.DEVICE_ID_FIELD,
            )
        }
        ?.ifEmpty { null }
        ?: DEFAULT_DEVICE_ID
