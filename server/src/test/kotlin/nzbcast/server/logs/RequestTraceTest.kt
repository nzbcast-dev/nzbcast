package nzbcast.server.logs

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.testing.testApplication
import nzbcast.api.redactUri
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RequestTraceTest {
    @Test
    fun redactsSensitiveQueryParametersCaseInsensitively() {
        assertEquals(
            expected = "/Items/1/Images/Primary?api_key=REDACTED&maxWidth=500",
            actual = redactUri("/Items/1/Images/Primary?api_key=secret&maxWidth=500"),
        )
        assertEquals(
            expected = "/Users/u/Items?ApiKey=REDACTED&X-Emby-Token=REDACTED&token=REDACTED&SortBy=Name",
            actual = redactUri("/Users/u/Items?ApiKey=a&X-Emby-Token=b&token=c&SortBy=Name"),
        )
        assertEquals(
            expected = "/health",
            actual = redactUri("/health"),
        )
    }

    @Test
    fun logsCompletedRequestsWithRedactedUriAndSkipsLogEndpoints() = testApplication {
        val lines = mutableListOf<String>()
        application {
            traceRequests(log = lines::add)
        }
        routing {
            get("/ping") { call.respond(HttpStatusCode.OK) }
            get("/logs") { call.respond(HttpStatusCode.OK) }
            get("/logs.txt") { call.respond(HttpStatusCode.OK) }
            get("/settings/stats") { call.respond(HttpStatusCode.OK) }
        }

        client.get("/ping?api_key=supersecret&foo=bar")
        client.get("/missing?ApiKey=othersecret")
        client.get("/logs?after=0")
        client.get("/logs.txt")
        client.get("/settings/stats")

        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("HTTP 200 GET /ping?api_key=REDACTED&foo=bar ("))
        assertTrue(lines[1].startsWith("HTTP 404 GET /missing?ApiKey=REDACTED ("))
    }

    @Test
    fun `runtime toggle controls whether requests are logged`() = testApplication {
        val lines = mutableListOf<String>()
        val toggle = RequestTraceToggle(initial = false)
        application {
            traceRequests(
                enabled = { toggle.enabled },
                log = lines::add,
            )
        }
        routing {
            get("/ping") { call.respond(HttpStatusCode.OK) }
            get("/logs/request-logging") { call.respond(HttpStatusCode.OK) }
            get("/enable-mid-flight") {
                toggle.enabled = true
                call.respond(HttpStatusCode.OK)
            }
        }

        client.get("/ping")
        assertEquals(0, lines.size)

        client.get("/enable-mid-flight")
        assertEquals(1, lines.size)
        assertEquals("HTTP 200 GET /enable-mid-flight (-)", lines[0])

        client.get("/ping")
        client.get("/logs/request-logging")
        assertEquals(2, lines.size)
        assertTrue(lines[1].startsWith("HTTP 200 GET /ping ("))

        toggle.enabled = false
        client.get("/ping")
        assertEquals(2, lines.size)
    }

    @Test
    fun `default request trace logs with the HTTP marker`() {
        val logger = LoggerFactory.getLogger("nzbcast.server.logs.RequestTrace") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        try {
            testApplication {
                application {
                    traceRequests()
                }
                routing {
                    get("/ping") { call.respond(HttpStatusCode.OK) }
                }
                client.get("/ping")
            }
        } finally {
            logger.detachAppender(appender)
            appender.stop()
        }

        val event = appender.list.single()
        assertEquals(LogLevel.HTTP, event.toLogLevel())
        assertTrue(event.formattedMessage.startsWith("HTTP 200 GET /ping ("))
    }
}
