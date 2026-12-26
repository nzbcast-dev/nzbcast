package nzbcast.server.logs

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

private const val PLUGIN_NAME = "RequestTrace"
private const val NANOS_PER_MILLISECOND = 1_000_000L
private const val UNKNOWN_STATUS = "-"
private val REQUEST_START_NANOS = AttributeKey<Long>("RequestTraceStartNanos")
private val IGNORED_TRACE_PATHS = setOf(
    ROUTE_LOGS,
    ROUTE_LOGS_DOWNLOAD,
)

/**
 * Logs one line per completed HTTP request with sensitive query parameters redacted. Skips `/logs` and `/logs.txt`
 * so polling the log viewer does not feed back into itself.
 */
fun Application.traceRequests(log: (String) -> Unit = ::println) {
    install(
        createApplicationPlugin(name = PLUGIN_NAME) {
            onCall { call ->
                call.attributes.put(REQUEST_START_NANOS, System.nanoTime())
            }
            on(ResponseSent) { call ->
                if (call.request.path() in IGNORED_TRACE_PATHS) return@on
                val status = call.response.status()?.value?.toString() ?: UNKNOWN_STATUS
                val elapsedMs = call.attributes
                    .getOrNull(REQUEST_START_NANOS)
                    ?.let { started -> (System.nanoTime() - started) / NANOS_PER_MILLISECOND }
                    ?: 0L
                val method = call.request.httpMethod.value
                val uri = redactUri(call.request.uri)
                log("HTTP $status $method $uri (${elapsedMs}ms)")
            }
        },
    )
}
