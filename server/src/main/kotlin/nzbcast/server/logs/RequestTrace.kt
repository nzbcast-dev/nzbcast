package nzbcast.server.logs

import io.github.oshai.kotlinlogging.KMarkerFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.application.install
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.uri
import io.ktor.util.AttributeKey
import nzbcast.api.redactUri
import nzbcast.server.settings.ROUTE_LOGS
import nzbcast.server.stats.ROUTE_STATS

private val logger = KotlinLogging.logger {}
private val HTTP_MARKER = KMarkerFactory.getMarker(HTTP_MARKER_NAME)
private const val PLUGIN_NAME = "RequestTrace"
private const val NANOS_PER_MILLISECOND = 1_000_000L
private const val UNKNOWN_STATUS = "-"
private const val UNKNOWN_ELAPSED = "-"
private val REQUEST_START_NANOS = AttributeKey<Long>("RequestTraceStartNanos")
private val IGNORED_TRACE_PATHS = setOf(
    ROUTE_LOGS,
    ROUTE_LOGS_DOWNLOAD,
    ROUTE_LOGS_REQUEST_LOGGING,
    ROUTE_STATS,
)

/**
 * Logs one line per completed HTTP request with sensitive query parameters redacted while [enabled] returns true.
 * Skips the log viewer's own requests, which would feed back into it, and the stats card's polling, which would crowd
 * everything else out.
 */
fun Application.traceRequests(
    enabled: () -> Boolean = { true },
    log: (String) -> Unit = { line ->
        logger.atInfo(marker = HTTP_MARKER) {
            message = line
        }
    },
) {
    install(
        createApplicationPlugin(name = PLUGIN_NAME) {
            onCall { call ->
                if (!enabled()) return@onCall
                call.attributes.put(REQUEST_START_NANOS, System.nanoTime())
            }
            on(ResponseSent) { call ->
                if (!enabled()) return@on
                if (call.request.path() in IGNORED_TRACE_PATHS) return@on
                val status = call.response.status()?.value?.toString() ?: UNKNOWN_STATUS
                val elapsed = call.attributes
                    .getOrNull(REQUEST_START_NANOS)
                    ?.let { started -> "${(System.nanoTime() - started) / NANOS_PER_MILLISECOND}ms" }
                    ?: UNKNOWN_ELAPSED
                val method = call.request.httpMethod.value
                val uri = redactUri(call.request.uri)
                log("HTTP $status $method $uri ($elapsed)")
            }
        },
    )
}
