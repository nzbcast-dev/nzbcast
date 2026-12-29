package nzbcast.server.logs

import kotlinx.serialization.Serializable

/** Request and response payload for toggling runtime HTTP request tracing on `/logs`. */
@Serializable
data class RequestLoggingState(val enabled: Boolean)
