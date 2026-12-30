package nzbcast.server.logs

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.ConsoleAppender
import ch.qos.logback.core.encoder.LayoutWrappingEncoder
import ch.qos.logback.core.rolling.FixedWindowRollingPolicy
import ch.qos.logback.core.rolling.SizeBasedTriggeringPolicy
import ch.qos.logback.core.status.Status
import ch.qos.logback.core.util.Duration
import ch.qos.logback.core.util.FileSize
import nzbcast.server.restrictToOwner
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists

private const val APPENDER_CONSOLE = "CONSOLE"
private const val APPENDER_FILE = "FILE"
private const val APPENDER_BUFFER = "BUFFER"
private const val NZBCAST_LOGGER_NAME = "nzbcast"
private const val ROLLED_INDEX = 1
private const val DEFAULT_MAX_FILE_SIZE = "1MB"
private val DEFAULT_CHECK_INCREMENT: Duration = Duration.buildBySeconds(1.0)

/** Live logging handles returned by [configureLogging]. */
internal class ConfiguredLogging(
    val logs: LogBuffer,
    private val onClose: () -> Unit,
) : Closeable {
    override fun close() = onClose()
}

/**
 * Configures Logback with a redacted console appender, a rolling owner-only [logFile] (`server.log` + `server.log.1`),
 * and an in-memory [LogBuffer] seeded from existing log files. Third-party loggers default to WARN while `nzbcast`
 * logs at INFO.
 */
internal fun configureLogging(
    logFile: Path,
    maxFileSize: String = DEFAULT_MAX_FILE_SIZE,
    checkIncrement: Duration = DEFAULT_CHECK_INCREMENT,
    context: LoggerContext = LoggerFactory.getILoggerFactory() as LoggerContext,
): ConfiguredLogging {
    Files.createDirectories(logFile.parent)
    val rolledFile = logFile.resolveSibling("${logFile.fileName}.$ROLLED_INDEX")
    // Older servers made rolled files readable by everyone.
    if (rolledFile.exists()) restrictToOwner(rolledFile)

    context.reset()
    // Logback's own failures go straight to stderr, since the appenders may be what broke.
    context.statusManager.add { status ->
        if (status.level >= Status.WARN) System.err.println(status)
    }

    val fileAppender = rollingFileAppender(
        context = context,
        logFile = logFile,
        rolledFile = rolledFile,
        maxFileSize = maxFileSize,
        checkIncrement = checkIncrement,
    )
    val logs = LogBuffer(onClear = fileAppender::clear)
    logs.loadFrom(listOf(rolledFile, logFile))
    fileAppender.start()

    val consoleAppender = consoleAppender(context)
    val bufferAppender = LogBufferAppender(logs = logs).apply {
        this.context = context
        name = APPENDER_BUFFER
        start()
    }

    val root = context.getLogger(Logger.ROOT_LOGGER_NAME)
    root.level = Level.WARN
    root.addAppender(consoleAppender)
    root.addAppender(fileAppender)
    root.addAppender(bufferAppender)

    context.getLogger(NZBCAST_LOGGER_NAME).level = Level.INFO

    return ConfiguredLogging(
        logs = logs,
        onClose = context::stop,
    )
}

private fun consoleAppender(context: LoggerContext): ConsoleAppender<ILoggingEvent> =
    ConsoleAppender<ILoggingEvent>().apply {
        this.context = context
        name = APPENDER_CONSOLE
        encoder = redactingEncoder(context) { time, level, text -> "$time ${level.name} $text" }
        start()
    }

private fun rollingFileAppender(
    context: LoggerContext,
    logFile: Path,
    rolledFile: Path,
    maxFileSize: String,
    checkIncrement: Duration,
): OwnerOnlyRollingFileAppender = OwnerOnlyRollingFileAppender(
    logFile = logFile,
    rolledFile = rolledFile,
).apply {
    this.context = context
    name = APPENDER_FILE
    file = logFile.toString()
    encoder = redactingEncoder(context) { time, level, text -> "$time\t${level.name}\t$text" }

    val appender = this
    rollingPolicy = FixedWindowRollingPolicy().apply {
        this.context = context
        setParent(appender)
        fileNamePattern = "$logFile.%i"
        minIndex = ROLLED_INDEX
        maxIndex = ROLLED_INDEX
        start()
    }
    triggeringPolicy = SizeBasedTriggeringPolicy<ILoggingEvent>().apply {
        this.context = context
        setMaxFileSize(FileSize.valueOf(maxFileSize))
        this.checkIncrement = checkIncrement
        start()
    }
}

private fun redactingEncoder(
    context: LoggerContext,
    formatLine: (time: String, level: LogLevel, text: String) -> String,
): LayoutWrappingEncoder<ILoggingEvent> {
    val layout = RedactingLayout(formatLine = formatLine).apply {
        this.context = context
        start()
    }
    return LayoutWrappingEncoder<ILoggingEvent>().apply {
        this.context = context
        charset = Charsets.UTF_8
        this.layout = layout
        start()
    }
}
