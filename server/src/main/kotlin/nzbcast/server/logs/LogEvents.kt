package nzbcast.server.logs

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import java.time.Instant
import java.time.ZoneId

internal const val HTTP_MARKER_NAME = "HTTP"

internal fun ILoggingEvent.toLogLevel(): LogLevel {
    if (markerList?.any { it.name == HTTP_MARKER_NAME } == true) return LogLevel.HTTP
    return when (level.toInt()) {
        Level.ERROR_INT -> LogLevel.ERROR
        Level.WARN_INT -> LogLevel.WARN
        else -> LogLevel.INFO
    }
}

internal fun ILoggingEvent.formattedTime(): String =
    Instant.ofEpochMilli(timeStamp).atZone(ZoneId.systemDefault()).toLocalTime().format(LOG_TIME_FORMAT)

internal fun ILoggingEvent.redactedLines(): List<String> = buildList {
    formattedMessage.orEmpty().lines().forEach { line -> add(line.redacted()) }
    throwableProxy?.let { proxy ->
        ThrowableProxyUtil
            .asString(proxy)
            .trimEnd('\r', '\n')
            .lines()
            .forEach { line -> add(line.redacted()) }
    }
}
