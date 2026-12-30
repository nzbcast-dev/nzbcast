package nzbcast.server.logs

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase

/** Logback appender that feeds redacted log lines and stack traces into [logs] for the `/logs` viewer. */
internal class LogBufferAppender(
    private val logs: LogBuffer,
) : AppenderBase<ILoggingEvent>() {
    override fun append(eventObject: ILoggingEvent) {
        val level = eventObject.toLogLevel()
        val time = eventObject.formattedTime()
        eventObject.redactedLines().forEach { line ->
            logs.add(
                text = line,
                level = level,
                time = time,
            )
        }
    }
}
