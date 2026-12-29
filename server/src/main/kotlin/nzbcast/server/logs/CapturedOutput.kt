package nzbcast.server.logs

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.PrintStream

/**
 * Sends everything the server prints, standard output and errors alike, to [logs] as well as where it went before
 * (the journal, under systemd), with secrets hidden in both.
 */
fun captureOutput(logs: LogBuffer) {
    System.setOut(
        PrintStream(
            LineTee(
                original = System.out,
                logs = logs,
                fromErrorStream = false,
            ),
            true,
            Charsets.UTF_8,
        ),
    )
    System.setErr(
        PrintStream(
            LineTee(
                original = System.err,
                logs = logs,
                fromErrorStream = true,
            ),
            true,
            Charsets.UTF_8,
        ),
    )
}

/** Passes each finished line, its secrets hidden, on to [original] and to [logs]. */
internal class LineTee(
    private val original: OutputStream,
    private val logs: LogBuffer,
    private val fromErrorStream: Boolean = false,
) : OutputStream() {
    private val line = ByteArrayOutputStream()

    @Synchronized
    override fun write(byte: Int) {
        if (byte != '\n'.code) {
            line.write(byte)
            return
        }
        val safe = line.toString(Charsets.UTF_8).trimEnd('\r').redacted()
        line.reset()
        original.write("$safe\n".toByteArray(Charsets.UTF_8))
        logs.add(
            text = safe,
            level = classifyLogLevel(
                text = safe,
                fromErrorStream = fromErrorStream,
            ),
        )
    }

    override fun flush() = original.flush()
}
