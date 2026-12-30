package nzbcast.server.logs

import java.nio.file.Path
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.io.path.exists
import kotlin.io.path.readLines

/**
 * The server's recent log lines kept in memory for the `/logs` page. On startup [loadFrom] seeds the buffer from
 * existing log files so restarts and settings reloads keep recent history; [onClear] lets the caller clear backing
 * files when `/logs` is cleared.
 */
class LogBuffer(
    internal val capacity: Int = 2000,
    private val clock: () -> LocalTime = LocalTime::now,
    private val onClear: () -> Unit = {},
) {
    private val lines = ArrayDeque<LogLine>()
    private var nextSeq = 0L

    /** Loads up to [capacity] trailing lines from [files] in order. */
    @Synchronized
    fun loadFrom(files: List<Path>) {
        files
            .filter { it.exists() }
            .flatMap { it.readLines() }
            .takeLast(capacity)
            .forEach(::rememberStored)
    }

    @Synchronized
    fun add(
        text: String,
        level: LogLevel = LogLevel.INFO,
        time: String = clock().format(LOG_TIME_FORMAT),
    ) {
        remember(
            time = time,
            level = level,
            text = text.redacted(),
        )
    }

    /**
     * Forgets every line in memory and invokes [onClear]. Numbering goes on, so a viewer asking after its last line
     * gets only new ones.
     */
    @Synchronized
    fun clear() {
        lines.clear()
        onClear()
    }

    /**
     * The lines after [seq]. A [seq] past the newest line comes from before a restart, which numbers lines from zero
     * again, so it gets every line.
     */
    @Synchronized
    fun after(seq: Long): List<LogLine> = if (seq >= nextSeq) lines.toList() else lines.filter { it.seq > seq }

    private fun rememberStored(stored: String) {
        val firstTab = stored.indexOf('\t')
        if (firstTab < 0) {
            remember(
                time = "",
                level = LogLevel.INFO,
                text = stored,
            )
            return
        }

        val time = stored.substring(
            startIndex = 0,
            endIndex = firstTab,
        )
        val rest = stored.substring(firstTab + 1)
        val secondTab = rest.indexOf('\t')
        val parsedLevel = if (secondTab > 0) {
            LogLevel.fromNameOrNull(
                rest.substring(
                    startIndex = 0,
                    endIndex = secondTab,
                ),
            )
        } else {
            null
        }
        val level = parsedLevel ?: LogLevel.INFO
        val text = if (parsedLevel != null) rest.substring(secondTab + 1) else rest

        remember(
            time = time,
            level = level,
            text = text,
        )
    }

    private fun remember(
        time: String,
        level: LogLevel,
        text: String,
    ) {
        lines.addLast(
            LogLine(
                seq = nextSeq++,
                time = time,
                text = text,
                level = level,
            ),
        )
        if (lines.size > capacity) lines.removeFirst()
    }
}

internal val LOG_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
