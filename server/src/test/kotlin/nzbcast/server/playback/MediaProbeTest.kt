package nzbcast.server.playback

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import nzbcast.api.MediaTrack
import nzbcast.api.Outcome
import nzbcast.api.ProbedMedia
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.Path
import kotlin.io.path.createTempFile
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val STREAM_BASE_URL = "http://127.0.0.1:8700"
private const val MISSING_FFPROBE = "/no/such/ffprobe"
private const val PROP_OS_NAME = "os.name"
private const val OS_WINDOWS_PREFIX = "Windows"
private const val PROP_JAVA_HOME = "java.home"
private const val BIN_DIR = "bin"
private const val JAVA_COMMAND = "java"
private const val WINDOWS_JAVA_COMMAND = "java.exe"

private val isWindows: Boolean = System.getProperty(PROP_OS_NAME).startsWith(
    prefix = OS_WINDOWS_PREFIX,
    ignoreCase = true,
)

class MediaProbeTest {
    private val sampleMedia = ProbedMedia(
        container = "matroska",
        durationSeconds = 120.0,
        video = MediaTrack.Video(
            index = 0,
            codec = "h264",
        ),
        audio = emptyList(),
    )

    @Test
    fun `a probe that fails or returns null is tried again, then cached on success`() = runTest {
        val attempts = AtomicInteger(0)
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = STREAM_BASE_URL,
            runProbe = { _, _ ->
                when (attempts.incrementAndGet()) {
                    1 -> throw IOException("stream closed")
                    2 -> throw IllegalStateException("bad output")
                    3 -> null
                    else -> sampleMedia
                }
            },
        )

        probe.use {
            assertEquals(
                expected = Outcome.Ok(null),
                actual = it.media("id"),
            )
            assertFails { it.media("id") }
            assertEquals(
                expected = Outcome.Ok(null),
                actual = it.media("id"),
            )
            assertEquals(
                expected = Outcome.Ok(sampleMedia),
                actual = it.media("id"),
            )
            assertEquals(
                expected = Outcome.Ok(sampleMedia),
                actual = it.media("id"),
            )
        }
        assertEquals(
            expected = 4,
            actual = attempts.get(),
        )
    }

    @Test
    fun `concurrent requests for the same stream share one probe`() = runTest {
        val attempts = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = STREAM_BASE_URL,
            runProbe = { _, _ ->
                attempts.incrementAndGet()
                started.complete(Unit)
                release.await()
                sampleMedia
            },
        )

        probe.use {
            val results = coroutineScope {
                val first = async { it.media("id") }
                started.await()
                val second = async(start = CoroutineStart.UNDISPATCHED) { it.media("id") }
                release.complete(Unit)
                listOf(first, second).awaitAll()
            }
            assertEquals(
                expected = listOf(Outcome.Ok(sampleMedia), Outcome.Ok(sampleMedia)),
                actual = results,
            )
        }
        assertEquals(
            expected = 1,
            actual = attempts.get(),
        )
    }

    @Test
    fun `cancelling the first caller does not cancel a concurrent caller sharing the probe`() = runTest {
        val attempts = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = STREAM_BASE_URL,
            runProbe = { _, _ ->
                attempts.incrementAndGet()
                started.complete(Unit)
                release.await()
                sampleMedia
            },
        )

        probe.use {
            val secondResult = coroutineScope {
                val first = async { it.media("id") }
                started.await()
                val second = async(start = CoroutineStart.UNDISPATCHED) { it.media("id") }
                first.cancel()
                release.complete(Unit)
                second.await()
            }
            assertEquals(
                expected = Outcome.Ok(sampleMedia),
                actual = secondResult,
            )
        }
        assertEquals(
            expected = 1,
            actual = attempts.get(),
        )
    }

    @Test
    fun `what ffprobe prints is read into the tracks and length, even when it then exits with an error`() = runTest {
        if (isWindows) return@runTest

        val output = """
            {"format": {"format_name": "matroska", "duration": "120.0"},
            "streams": [{"index": 0, "codec_type": "video", "codec_name": "h264"}]}
        """.trimIndent()
        val probe = probeRunning(ffprobeScript("echo '$output'; exit 1"))

        probe.use {
            assertEquals(
                expected = Outcome.Ok(sampleMedia.copy(sizeBytes = 1024L)),
                actual = it.media("id"),
            )
        }
    }

    @Test
    fun `a missing ffprobe is unavailable every time, not an unreadable release`() = runTest {
        val probe = probeRunning(MISSING_FFPROBE)

        probe.use { mediaProbe ->
            repeat(2) { assertIs<Outcome.Unavailable>(mediaProbe.media("id")) }
        }
    }

    @Test
    fun `an ffprobe that starts but always fails is unavailable, not an unreadable release`() = runTest {
        if (isWindows) return@runTest

        val probe = probeRunning("false")

        probe.use { assertIs<Outcome.Unavailable>(it.media("id")) }
    }

    @Test
    fun `a working ffprobe that fails on a release leaves the blame on the release`() = runTest {
        // Java stands in for ffprobe: it prints its version, and refuses the probe's other arguments.
        val probe = probeRunning(javaCommand())

        probe.use {
            assertEquals(
                expected = Outcome.Ok(null),
                actual = it.media("id"),
            )
        }
    }

    @Test
    fun `a probe killed for taking too long leaves the blame on the release when ffprobe works`() = runTest {
        if (isWindows) return@runTest

        val probe = hangingProbe(versionExitCode = 0)

        probe.use {
            assertEquals(
                expected = Outcome.Ok(null),
                actual = it.media("id"),
            )
        }
    }

    @Test
    fun `a probe killed for taking too long is unavailable when ffprobe is broken`() = runTest {
        if (isWindows) return@runTest

        val probe = hangingProbe(versionExitCode = 1)

        probe.use { assertIs<Outcome.Unavailable>(it.media("id")) }
    }

    @Test
    fun `an ffprobe stopped from outside, as by a restart, does not blame the release`() = runTest {
        if (isWindows) return@runTest

        // A process can inherit that it ignores SIGHUP and SIGINT, so the script only exits as they would end it.
        val waysToStop = listOf("exit 129", "exit 130", "kill -TERM $$")

        waysToStop.forEach { stop ->
            val probe = probeRunning(ffprobeScript(stop))

            probe.use {
                assertIs<Outcome.Unavailable>(
                    value = it.media("id"),
                    message = "after $stop",
                )
            }
        }
    }

    @Test
    fun `an ffprobe that crashes on a release leaves the blame on the release`() = runTest {
        if (isWindows) return@runTest

        val probe = probeRunning(ffprobeScript("kill -SEGV $$"))

        probe.use {
            assertEquals(
                expected = Outcome.Ok(null),
                actual = it.media("id"),
            )
        }
    }

    @Test
    fun `closing during a probe that hangs stops ffprobe`() = runBlocking {
        if (isWindows) return@runBlocking

        val processIdFile = createTempFile("ffprobe-pid")
        val probe = probeRunning(
            ffprobeCommand = ffprobeScript("echo $$ > '$processIdFile'; exec sleep 30"),
            probeTimeout = 1.minutes,
        )
        val caller = launch(Dispatchers.Default) { probe.media("id") }
        val ffprobe = withTimeout(5.seconds) { awaitProcess(processIdFile) }

        probe.close()

        try {
            withTimeout(5.seconds) {
                ffprobe.onExit().await()
                caller.join()
            }
        } finally {
            ffprobe.destroyForcibly()
        }
    }

    @Test
    fun `everyone waiting on a probe learns that ffprobe is unusable`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = STREAM_BASE_URL,
            runProbe = { _, _ ->
                started.complete(Unit)
                release.await()
                throw FfprobeUnusableException(
                    message = "not installed",
                    cause = IOException("error=2"),
                )
            },
        )

        probe.use {
            val results = coroutineScope {
                val first = async { it.media("id") }
                started.await()
                val second = async(start = CoroutineStart.UNDISPATCHED) { it.media("id") }
                release.complete(Unit)
                listOf(first, second).awaitAll()
            }
            results.forEach { result -> assertIs<Outcome.Unavailable>(result) }
        }
    }

    @Test
    fun `an unusable ffprobe is reported at startup, a working one is not`() = runTest {
        assertEquals(
            expected = listOf(Level.ERROR),
            actual = levelsLoggedAtStartup(MISSING_FFPROBE),
        )
        assertEquals(
            expected = emptyList(),
            actual = levelsLoggedAtStartup(javaCommand()),
        )
    }

    private fun javaCommand(): String = Path(
        System.getProperty(PROP_JAVA_HOME),
        BIN_DIR,
        if (isWindows) WINDOWS_JAVA_COMMAND else JAVA_COMMAND,
    ).toString()

    private fun probeRunning(
        ffprobeCommand: String,
        probeTimeout: Duration = 10.seconds,
    ): MediaProbe = MediaProbe(
        streamSize = { 1024L },
        streamBaseUrl = STREAM_BASE_URL,
        ffprobeCommand = ffprobeCommand,
        probeTimeout = probeTimeout,
    )

    private suspend fun levelsLoggedAtStartup(ffprobeCommand: String): List<Level> {
        val logger = LoggerFactory.getLogger(MediaProbe::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        try {
            probeRunning(ffprobeCommand).use { it.reportIfUnusable() }
        } finally {
            logger.detachAppender(appender)
            appender.stop()
        }

        return appender.list.map { it.level }
    }

    /** A probe whose ffprobe starts its output, then hangs. Asked for its version, it exits with [versionExitCode]. */
    private fun hangingProbe(versionExitCode: Int): MediaProbe = probeRunning(
        ffprobeCommand = ffprobeScript(
            commands = """
                echo "{"
                exec sleep 30
            """.trimIndent(),
            versionExitCode = versionExitCode,
        ),
        probeTimeout = 500.milliseconds,
    )

    private suspend fun awaitProcess(processIdFile: Path): ProcessHandle {
        while (true) {
            val processId = processIdFile.readText().trim().toLongOrNull()
            if (processId != null) return ProcessHandle.of(processId).orElseThrow()

            delay(20.milliseconds)
        }
    }

    /**
     * The path of a shell script to run in place of ffprobe. Asked for its version it exits with [versionExitCode];
     * asked anything else it runs [commands].
     */
    private fun ffprobeScript(
        commands: String,
        versionExitCode: Int = 0,
    ): String {
        val script = createTempFile("ffprobe").toFile()
        script.deleteOnExit()
        script.writeText(
            listOf(
                "#!/bin/sh",
                "[ \"$1\" = \"-version\" ] && exit $versionExitCode",
                commands,
            ).joinToString(
                separator = "\n",
                postfix = "\n",
            ),
        )
        script.setExecutable(true)

        return script.path
    }
}
