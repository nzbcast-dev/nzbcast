package nzbcast.desktop.windows

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readText
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val DEFAULT_COMMAND_TIMEOUT = 10.seconds

/** Exit status and combined output of a subprocess run by Windows integration code. */
internal class CommandResult(
    val exitCode: Int,
    val output: String,
)

internal fun runProcess(
    command: List<String>,
    timeout: Duration = DEFAULT_COMMAND_TIMEOUT,
): CommandResult {
    val outputFile = createTempFile()
    val process = ProcessBuilder(command)
        .redirectErrorStream(true)
        .redirectOutput(outputFile.toFile())
        .start()

    try {
        val finished = process.waitFor(
            timeout.inWholeMilliseconds,
            TimeUnit.MILLISECONDS,
        )
        if (!finished) throw IOException("${command.first()} timed out after $timeout")

        return CommandResult(
            exitCode = process.exitValue(),
            output = outputFile.readText(),
        )
    } finally {
        process.destroyForcibly()
        outputFile.deleteIfExists()
    }
}
