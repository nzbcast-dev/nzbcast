package nzbcast.server.logs

import kotlinx.serialization.Serializable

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
