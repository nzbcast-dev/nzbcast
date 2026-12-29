package nzbcast.server.logs

import kotlinx.serialization.Serializable

private const val HTTP_TRACE_PREFIX = "HTTP "

private val ERROR_MARKERS = listOf(
    "failed",
    "could not ",
    " is dead:",
    "exception",
    "error:",
    "caused by:",
)

private val WARN_MARKERS = listOf(
    "refused",
    "missing",
    "not answered",
    "lacks ",
)

/** Severity or category for one [LogLine], used for styling and filtering in the `/logs` viewer. */
@Serializable
enum class LogLevel {
    ERROR,
    WARN,
    INFO,
    HTTP,
    ;

    companion object {
        internal fun fromNameOrNull(name: String): LogLevel? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Classifies a captured log line by stream origin and message markers. `System.err` is authoritative for
 * [LogLevel.ERROR]; `System.out` classification is a lightweight heuristic over known server messages.
 */
internal fun classifyLogLevel(
    text: String,
    fromErrorStream: Boolean = false,
): LogLevel {
    if (fromErrorStream) return LogLevel.ERROR
    if (text.startsWith(HTTP_TRACE_PREFIX)) return LogLevel.HTTP

    val lower = text.lowercase()
    if (ERROR_MARKERS.any { it in lower }) return LogLevel.ERROR
    if (WARN_MARKERS.any { it in lower }) return LogLevel.WARN
    return LogLevel.INFO
}
