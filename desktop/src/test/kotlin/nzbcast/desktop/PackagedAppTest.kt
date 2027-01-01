package nzbcast.desktop

import com.sun.net.httpserver.HttpServer
import org.jetbrains.skiko.hostOs
import java.io.IOException
import java.net.HttpURLConnection.HTTP_OK
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Set by the packagedTest task in desktop/build.gradle.kts. */
private const val PROP_PACKAGED_APP = "nzbcast.packaged-app"

/** One second of a test pattern and a tone, made with FFmpeg for this test. */
private const val SAMPLE = "/sample.mkv"
private const val COMMAND_TIMEOUT_SECONDS = 30L
private const val PROCESS_CLEANUP_TIMEOUT_SECONDS = 1L
private const val HTTP_SCHEME = "http"
private const val LOOPBACK_HOST = "127.0.0.1"
private const val RESOURCES_DIR = "resources"

class PackagedAppTest {
    private val appPath = System.getProperty(PROP_PACKAGED_APP)
    private val appDir = Path(appPath).resolve(if (hostOs.isMacOS) "Contents/app" else "app")

    @Test
    fun `its own ffprobe reads the tracks of a stream`() {
        val resourcesDir = appDir.resolve(RESOURCES_DIR)
        val ffprobe = ffprobeCommand(resourcesDir = resourcesDir.toString())
        assertTrue(
            actual = Path(ffprobe).startsWith(Path(appPath)),
            message = "The app has no ffprobe of its own",
        )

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

    /** Without this, ffprobeCommand would look on the `PATH`, where packaged apps may find nothing. */
    @Test
    fun `its launcher tells it where its resources are`() {
        val launcherOptions = appDir.resolve("$APP_NAME.cfg").readLines()
        val expected = if (hostOs.isWindows) {
            setOf(
                $$"java-options=-D$$PROP_RESOURCES_DIR=$APPDIR/$$RESOURCES_DIR",
                $$"java-options=-D$$PROP_RESOURCES_DIR=$APPDIR\\$$RESOURCES_DIR",
            )
        } else {
            setOf($$"java-options=-D$$PROP_RESOURCES_DIR=$APPDIR/$$RESOURCES_DIR")
        }

        assertTrue(
            actual = launcherOptions.any { it in expected },
            message = "Expected $PROP_RESOURCES_DIR in $launcherOptions",
        )
    }

    @Test
    fun `its signature is valid with ffprobe inside`() {
        if (!hostOs.isMacOS) return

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
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName(LOOPBACK_HOST), 0), 0)

        server.createContext(SAMPLE) { exchange ->
            exchange.use {
                it.sendResponseHeaders(HTTP_OK, sample.size.toLong())
                it.responseBody.write(sample)
            }
        }

        server.start()

        return try {
            val url = URI(
                HTTP_SCHEME,
                null,
                LOOPBACK_HOST,
                server.address.port,
                SAMPLE,
                null,
                null,
            ).toASCIIString()
            block(url)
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
            process.waitFor(PROCESS_CLEANUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            try {
                outputFile.deleteIfExists()
            } catch (_: IOException) {
                // Best-effort cleanup so a locked temp file never masks the test failure.
            }
        }
    }
}
