package nzbcast.server.logs

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.util.cio.ChannelWriteException
import io.ktor.utils.io.ClosedByteChannelException
import io.ktor.utils.io.ClosedWriteChannelException
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.SocketException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportFailuresTest {
    @Test
    fun `server faults log and answer 500 while bad requests, cancellations, and committed disconnects stay quiet`() {
        val logger = LoggerFactory.getLogger("nzbcast.server.logs.ReportFailures") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        try {
            testApplication {
                application {
                    reportFailures()
                    routing {
                        get("/broken") { error("the database is gone") }
                        get("/bad") { throw BadRequestException("no id") }
                        get("/cancelled") { throw CancellationException("client left") }
                        get("/upstream-reset") { throw SocketException("Connection reset") }
                        get("/uncommitted-channel") {
                            throw ChannelWriteException(
                                message = "Cannot write to channel",
                                exception = IOException("Broken pipe"),
                            )
                        }
                        get("/committed-disconnect") {
                            call.respondBytesWriter {
                                writeFully(byteArrayOf(1, 2, 3))
                                flush()
                                throw ChannelWriteException(
                                    message = "Cannot write to channel",
                                    exception = ClosedWriteChannelException(IOException("Broken pipe")),
                                )
                            }
                        }
                        get("/committed-reset") {
                            call.respondBytesWriter {
                                writeFully(byteArrayOf(1, 2, 3))
                                flush()
                                throw ClosedByteChannelException(IOException("Connection reset by peer"))
                            }
                        }
                    }
                }
                assertEquals(HttpStatusCode.InternalServerError, client.get("/broken").status)
                assertEquals(HttpStatusCode.BadRequest, client.get("/bad").status)
                assertEquals(HttpStatusCode.InternalServerError, client.get("/upstream-reset").status)
                assertEquals(HttpStatusCode.InternalServerError, client.get("/uncommitted-channel").status)
                val _ = runCatching { client.get("/cancelled") }
                val _ = runCatching { client.get("/committed-disconnect") }
                val _ = runCatching { client.get("/committed-reset") }
            }
        } finally {
            logger.detachAppender(appender)
            appender.stop()
        }
        val log = appender.list.joinToString("\n") { event ->
            buildString {
                append(event.formattedMessage)
                event.throwableProxy?.let { append('\n').append(it.message) }
            }
        }
        assertTrue("GET /broken failed" in log)
        assertTrue("the database is gone" in log)
        assertTrue("GET /upstream-reset failed" in log)
        assertTrue("GET /uncommitted-channel failed" in log)
        assertTrue("/bad" !in log)
        assertTrue("/cancelled" !in log)
        assertTrue("/committed-disconnect" !in log)
        assertTrue("/committed-reset" !in log)
    }

    @Test
    fun `isClientDisconnect matches Ktor channel-close exceptions and not bare socket or IO errors`() {
        assertTrue(ChannelWriteException("Cannot write", IOException("Broken pipe")).isClientDisconnect())
        assertTrue(ClosedWriteChannelException(IOException("Broken pipe")).isClientDisconnect())
        assertTrue(ClosedByteChannelException(IOException("Connection reset by peer")).isClientDisconnect())
        assertFalse(SocketException("Connection reset").isClientDisconnect())
        assertFalse(RuntimeException(IOException("Broken pipe")).isClientDisconnect())
        assertFalse(IOException("No space left on device").isClientDisconnect())
    }
}
