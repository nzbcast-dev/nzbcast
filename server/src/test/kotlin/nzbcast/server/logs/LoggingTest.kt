package nzbcast.server.logs

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.LoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxy
import ch.qos.logback.classic.util.LogbackMDCAdapter
import ch.qos.logback.core.util.Duration
import nzbcast.server.isPosix
import org.slf4j.MarkerFactory
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoggingTest {
    private fun testLoggerContext(): LoggerContext = LoggerContext().apply {
        mdcAdapter = LogbackMDCAdapter()
    }

    @Test
    fun `a restart reads the lines back and a seq from before it gets them all`() {
        val file = createTempDirectory().resolve("server.log")
        val firstContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = firstContext,
        ).use {
            val logger = firstContext.getLogger("nzbcast.test")
            repeat(5) { logger.info("line $it") }
        }

        val secondContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = secondContext,
        ).use { logging ->
            secondContext.getLogger("nzbcast.test").info("started")
            assertEquals(
                expected = (0..4).map { "line $it" } + "started",
                actual = logging.logs.after(-1).map { it.text },
            )
            assertEquals(6, logging.logs.after(99).size)
        }
    }

    @Test
    fun `a full file rolls over, keeps owner-only permissions on both files, and reads both back`() {
        val file = createTempDirectory().resolve("server.log")
        val rolled = file.resolveSibling("server.log.1")
        val firstContext = testLoggerContext()
        configureLogging(
            logFile = file,
            maxFileSize = "200",
            checkIncrement = Duration.buildByMilliseconds(0.0),
            context = firstContext,
        ).use {
            val logger = firstContext.getLogger("nzbcast.test")
            repeat(10) { logger.info("line $it padding") }
        }

        assertTrue(rolled.exists())
        if (isPosix(file)) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(rolled)))
        }

        val secondContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = secondContext,
        ).use { logging ->
            assertEquals(
                expected = (0 until 10).map { "line $it padding" },
                actual = logging.logs.after(-1).map { it.text },
            )
        }
    }

    @Test
    fun `file and buffer redact secrets from both messages and throwables`() {
        val file = createTempDirectory().resolve("server.log")
        val context = testLoggerContext()
        configureLogging(
            logFile = file,
            context = context,
        ).use { logging ->
            val logger = context.getLogger("nzbcast.test")
            logger.error(
                "GET /api?apikey=abc123",
                IllegalStateException("failed with password=hunter2"),
            )

            val lines = logging.logs.after(-1)
            assertTrue(lines.any { [_, _, text, level] -> text == "GET /api?apikey=***" && level == LogLevel.ERROR })
            assertTrue(lines.any { [_, _, text, level] -> "password=***" in text && level == LogLevel.ERROR })
            assertTrue(lines.none { "abc123" in it.text || "hunter2" in it.text })
        }

        val onDisk = file.readText()
        assertTrue("apikey=***" in onDisk)
        assertTrue("password=***" in onDisk)
        assertFalse("abc123" in onDisk)
        assertFalse("hunter2" in onDisk)
    }

    @Test
    fun `console layout redacts secrets in both messages and throwables`() {
        val layout = RedactingLayout { _, level, text -> "${level.name} $text" }
        val event = LoggingEvent().apply {
            level = Level.ERROR
            message = "GET /api?apikey=abc123"
            timeStamp = 0L
            setThrowableProxy(ThrowableProxy(IllegalStateException("bad password=hunter2")))
        }

        val rendered = layout.doLayout(event)
        assertTrue("ERROR GET /api?apikey=***\n" in rendered)
        assertTrue("bad password=***" in rendered)
        assertFalse("abc123" in rendered)
        assertFalse("hunter2" in rendered)
    }

    @Test
    fun `log files are readable by their owner only`() {
        val file = createTempDirectory().resolve("server.log")
        file.writeText("12:00:00\told\n")
        if (!isPosix(file)) return
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"))

        configureLogging(
            logFile = file,
            context = testLoggerContext(),
        ).close()
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))

        val fresh = createTempDirectory().resolve("server.log")
        val freshContext = testLoggerContext()
        configureLogging(
            logFile = fresh,
            context = freshContext,
        ).use {
            freshContext.getLogger("nzbcast.test").info("new")
        }
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(fresh)))
    }

    @Test
    fun `clearing forgets every line, also after a restart, and numbering goes on`() {
        val file = createTempDirectory().resolve("server.log")
        val firstContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = firstContext,
        ).use { logging ->
            val logger = firstContext.getLogger("nzbcast.test")
            repeat(3) { logger.info("old $it") }
            logging.logs.clear()
            logger.info("new")
            assertEquals(listOf("new"), logging.logs.after(2).map { it.text })
        }

        val secondContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = secondContext,
        ).use { logging ->
            assertEquals(listOf("new"), logging.logs.after(-1).map { it.text })
        }
    }

    @Test
    fun `a failed clear still reopens the log file for later lines`() {
        val dir = createTempDirectory()
        val file = dir.resolve("server.log")
        val blocker = dir.resolve("server.log.1")
        val context = testLoggerContext()
        configureLogging(
            logFile = file,
            context = context,
        ).use { logging ->
            val logger = context.getLogger("nzbcast.test")
            logger.info("before")
            Files.createDirectory(blocker)
            blocker.resolve("keep").writeText("non-empty")

            assertFails { logging.logs.clear() }
            logger.info("after failed clear")
        }

        assertTrue("after failed clear" in file.readText())
    }

    @Test
    fun `levels and markers are preserved across restarts, legacy files load, and third-party info is filtered`() {
        val file = createTempDirectory().resolve("server.log")
        file.writeText(
            "11:59:00\tServer started\n" +
                "11:59:01\t\tat nzbcast.Example(Example.kt:1)\n",
        )

        val firstContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = firstContext,
        ).use {
            val nzbcastLogger = firstContext.getLogger("nzbcast.test")
            val thirdPartyLogger = firstContext.getLogger("io.ktor.test")
            thirdPartyLogger.info("noisy framework info")
            thirdPartyLogger.warn("framework warning")
            nzbcastLogger.info(MarkerFactory.getMarker(HTTP_MARKER_NAME), "HTTP 200 GET /health (1ms)")
            nzbcastLogger.error("Indexer 1 failed: timeout")
            nzbcastLogger.warn("Jellyfin API not answered: GET /Unknown")
        }

        val secondContext = testLoggerContext()
        configureLogging(
            logFile = file,
            context = secondContext,
        ).use { logging ->
            assertEquals(
                expected = listOf(
                    LogLevel.INFO to "Server started",
                    LogLevel.INFO to "\tat nzbcast.Example(Example.kt:1)",
                    LogLevel.WARN to "framework warning",
                    LogLevel.HTTP to "HTTP 200 GET /health (1ms)",
                    LogLevel.ERROR to "Indexer 1 failed: timeout",
                    LogLevel.WARN to "Jellyfin API not answered: GET /Unknown",
                ),
                actual = logging.logs.after(-1).map { [_, _, text, level] -> level to text },
            )
        }
    }
}
