package nzbcast.server.logs

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parseHeaderValue
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import nzbcast.server.access.refuseCrossSite
import nzbcast.server.settings.ROUTE_LOGS

internal const val ROUTE_LOGS_DOWNLOAD = "/logs.txt"
internal const val ROUTE_LOGS_REQUEST_LOGGING = "$ROUTE_LOGS/request-logging"
internal const val QUERY_AFTER = "after"
internal const val LOGS_FILENAME = "nzbcast-logs.txt"

/**
 * GET /logs: renders an HTML log viewer for browsers, or returns JSON lines (including `?after=<seq>` for polling).
 * GET /logs.txt: downloads all kept lines as a plain text file. DELETE /logs: clears them.
 * POST /logs/request-logging: toggles runtime HTTP request tracing for the current server session.
 */
class LogRoutes(
    private val logs: LogBuffer,
    private val requestTrace: RequestTraceToggle,
) {
    fun mount(route: Route) = with(route) {
        get(ROUTE_LOGS) {
            if (call.wantsHtml()) {
                call.respondHtml {
                    logsPage(
                        lines = logs.after(-1),
                        maxLines = logs.capacity,
                        requestLoggingEnabled = requestTrace.enabled,
                    )
                }
                return@get
            }
            call.respond(logs.after(call.request.queryParameters[QUERY_AFTER]?.toLongOrNull() ?: -1))
        }
        delete(ROUTE_LOGS) {
            if (call.refuseCrossSite()) return@delete
            logs.clear()
            call.respond(HttpStatusCode.NoContent)
        }
        post(ROUTE_LOGS_REQUEST_LOGGING) {
            if (call.refuseCrossSite()) return@post
            val update = call.receive<RequestLoggingState>()
            requestTrace.enabled = update.enabled
            call.respond(RequestLoggingState(enabled = requestTrace.enabled))
        }
        get(ROUTE_LOGS_DOWNLOAD) {
            call.response.header(
                name = HttpHeaders.ContentDisposition,
                value = ContentDisposition.Attachment
                    .withParameter(ContentDisposition.Parameters.FileName, LOGS_FILENAME)
                    .toString(),
            )
            call.respondText(
                text = logs.after(-1).joinToString(separator = "") { "${it.time}  ${it.text}\n" },
                contentType = ContentType.Text.Plain,
            )
        }
    }
}

private fun ApplicationCall.wantsHtml(): Boolean {
    if (request.queryParameters[QUERY_AFTER] != null) return false
    val accept = request.headers[HttpHeaders.Accept] ?: return false
    val items = parseHeaderValue(accept)
    val htmlQuality = items
        .filter { it.value.equals(ContentType.Text.Html.toString(), ignoreCase = true) }
        .maxOfOrNull { it.quality }
        ?: 0.0
    if (htmlQuality <= 0.0) return false
    val jsonQuality = items
        .filter { it.value.equals(ContentType.Application.Json.toString(), ignoreCase = true) }
        .maxOfOrNull { it.quality }
        ?: 0.0
    return htmlQuality >= jsonQuality
}
