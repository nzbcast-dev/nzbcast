package nzbcast.server.settings.testing

import kotlinx.serialization.Serializable

/** Payload for testing a TMDB read access token against TMDB's authentication endpoint. */
@Serializable
data class TmdbTestRequest(
    val token: String? = null,
    val useSaved: Boolean = false,
    val userAgent: String? = null,
)
