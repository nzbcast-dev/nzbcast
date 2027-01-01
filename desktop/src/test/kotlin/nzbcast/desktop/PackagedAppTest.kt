package nzbcast.desktop

import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection.HTTP_OK
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Set by the packagedTest task in desktop/build.gradle.kts. */
private const val PROP_PACKAGED_APP = "nzbcast.packaged-app"

/** One second of a test pattern and a tone, made with FFmpeg for this test. */
private const val SAMPLE = "/sample.mkv"
private const val COMMAND_TIMEOUT_SECONDS = 30L

class PackagedAppTest {
    private val appPath = System.getProperty(PROP_PACKAGED_APP)

    @Test
    fun `its own ffprobe reads the tracks of a stream`() {
        val ffprobe = ffprobeCommand(resourcesDir = "$appPath/Contents/app/resources")
        assertTrue(ffprobe.startsWith(appPath), "The app has no ffprobe of its own")

        val tracks = withSampleServer { url ->
            runCommand(
                ffprobe,
                "-v",
                "error",
                "-show_entries",
                "stream=codec_name,pix_fmt,channels",
                "-of",
                "csv=print_section=0",
                url,
            )
        }

        assertEquals(
            expected = listOf("hevc,yuv420p10le", "eac3,6", "subrip"),
            actual = tracks.lines(),
        )
    }

    /** Without this, ffprobeCommand would look on the `PATH`, where apps opened from Finder find nothing. */
    @Test
    fun `its launcher tells it where its resources are`() {
        val launcherOptions = Path(appPath, "Contents/app/$APP_NAME.cfg").readLines()

        assertContains(
            iterable = launcherOptions,
            element = $$"java-options=-D$$PROP_RESOURCES_DIR=$APPDIR/resources",
        )
    }

    @Test
    fun `its signature is valid with ffprobe inside`() {
        runCommand(
            "codesign",
            "--verify",
            "--deep",
            "--strict",
            appPath,
        )
    }

    /** Serves the sample at the address [block] is given, as the server does with a release. */
    private fun <T> withSampleServer(block: (url: String) -> T): T {
        val sample = assertNotNull(javaClass.getResourceAsStream(SAMPLE)).use { it.readBytes() }
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

        server.createContext(SAMPLE) { exchange ->
            exchange.use {
                it.sendResponseHeaders(HTTP_OK, sample.size.toLong())
                it.responseBody.write(sample)
            }
        }

        server.start()

        return try {
            block("http://localhost:${server.address.port}$SAMPLE")
        } finally {
            server.stop(0)
        }
    }

    /** What the command prints, once it has succeeded. It prints to a file, since a full pipe would block it. */
    private fun runCommand(vararg command: String): String {
        val outputFile = createTempFile()
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .redirectOutput(outputFile.toFile())
            .start()

        try {
            val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val output = outputFile.readText().trim()

            assertTrue(finished, "${command.first()} did not finish: $output")
            assertEquals(
                expected = 0,
                actual = process.exitValue(),
                message = output,
            )

            return output
        } finally {
            process.destroyForcibly()
            outputFile.deleteIfExists()
        }
    }
}
