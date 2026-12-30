package nzbcast.server.logs

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.LayoutBase

/** Logback layout that redacts secrets from every message and stack trace line before writing to console or disk. */
internal class RedactingLayout(
    private val formatLine: (time: String, level: LogLevel, text: String) -> String,
) : LayoutBase<ILoggingEvent>() {
    override fun doLayout(event: ILoggingEvent): String {
        val time = event.formattedTime()
        val level = event.toLogLevel()
        return buildString {
            event.redactedLines().forEach { line ->
                append(formatLine(time, level, line))
                append('\n')
            }
        }
    }
}
