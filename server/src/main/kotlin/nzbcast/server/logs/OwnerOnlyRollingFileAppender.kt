package nzbcast.server.logs

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.rolling.RollingFileAppender
import nzbcast.server.createOwnerOnlyFile
import nzbcast.server.restrictToOwner
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.withLock
import kotlin.io.path.exists

/** Rolling log file that only its owner can read, including across rollovers and `/logs` clears. */
internal class OwnerOnlyRollingFileAppender(
    private val logFile: Path,
    private val rolledFile: Path,
) : RollingFileAppender<ILoggingEvent>() {
    override fun openFile(fileName: String) {
        val path = Path.of(fileName)
        if (path.exists()) restrictToOwner(path) else createOwnerOnlyFile(path)
        super.openFile(fileName)
    }

    /** Deletes both active and rolled log files under Logback's stream lock, then reopens [logFile]. */
    fun clear() = streamWriteLock.withLock {
        closeOutputStream()
        try {
            Files.deleteIfExists(logFile)
            Files.deleteIfExists(rolledFile)
        } finally {
            openFile(logFile.toString())
        }
    }
}
