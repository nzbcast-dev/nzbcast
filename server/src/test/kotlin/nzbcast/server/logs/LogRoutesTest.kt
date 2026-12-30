package nzbcast.server.logs

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LogRoutesTest {
    @Test
    fun `GET logs renders HTML viewer for browsers and JSON for API and polling callers`() = testApplication {
        val buffer = LogBuffer()
        buffer.add("Server started")
        buffer.add("Playing <Episode 1>")
        buffer.add(
            text = "Stream failed",
            level = LogLevel.ERROR,
        )

        application {
            install(ContentNegotiation) { json() }
            routing {
                LogRoutes(
                    logs = buffer,
                    requestTrace = RequestTraceToggle(),
                ).mount(this)
            }
        }

        val htmlResponse = client.get("/logs") {
            header(
                key = HttpHeaders.Accept,
                value = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            )
        }
        assertEquals(HttpStatusCode.OK, htmlResponse.status)
        assertEquals(ContentType.Text.Html, htmlResponse.contentType()?.withoutParameters())
        val html = htmlResponse.bodyAsText()
        assertTrue("NzbCast logs" in html)
        assertTrue("Server started" in html)
        assertTrue("Playing &lt;Episode 1&gt;" in html)
        assertTrue("href=\"/logs.txt\"" in html)
        assertTrue("href=\"/settings\"" in html)
        assertTrue("id=\"log-search\"" in html)
        assertTrue("id=\"level-filters\"" in html)
        assertTrue("id=\"pause-tail\"" in html)
        assertTrue("id=\"toggle-request-logging\"" in html)
        assertTrue("id=\"stream-badge\"" in html)
        assertTrue("id=\"visible-count\"" in html)
        assertTrue("Showing 3 entries" in html)
        assertTrue("data-level=\"INFO\"" in html)
        assertTrue("class=\"log-row is-error\" data-level=\"ERROR\"" in html)
        assertTrue("--ground:" in html)
        assertTrue(".log-console {" in html)

        val jsonResponse = client.get("/logs") {
            header(
                key = HttpHeaders.Accept,
                value = "application/json",
            )
        }
        assertEquals(HttpStatusCode.OK, jsonResponse.status)
        assertEquals(ContentType.Application.Json, jsonResponse.contentType()?.withoutParameters())
        val json = jsonResponse.bodyAsText()
        assertTrue(""""text":"Server started"""" in json)
        assertTrue(""""level":"INFO"""" in json)

        val afterResponse = client.get("/logs?after=0") {
            header(
                key = HttpHeaders.Accept,
                value = "text/html,application/json",
            )
        }
        assertEquals(ContentType.Application.Json, afterResponse.contentType()?.withoutParameters())
        val afterJson = afterResponse.bodyAsText()
        assertFalse("Server started" in afterJson)
        assertTrue("Playing <Episode 1>" in afterJson)
    }

    @Test
    fun `GET logs txt serves downloadable plain text and DELETE clears the buffer`() = testApplication {
        val buffer = LogBuffer()
        buffer.add("Line one")

        application {
            install(ContentNegotiation) { json() }
            routing {
                LogRoutes(
                    logs = buffer,
                    requestTrace = RequestTraceToggle(),
                ).mount(this)
            }
        }

        val download = client.get("/logs.txt")
        assertEquals(HttpStatusCode.OK, download.status)
        assertEquals(ContentType.Text.Plain, download.contentType()?.withoutParameters())
        assertTrue(download.headers[HttpHeaders.ContentDisposition]?.contains("nzbcast-logs.txt") == true)
        assertTrue("Line one" in download.bodyAsText())

        val cleared = client.delete("/logs") {
            header(
                key = HttpHeaders.Host,
                value = "localhost",
            )
            header(
                key = HttpHeaders.Origin,
                value = "http://localhost",
            )
        }
        assertEquals(HttpStatusCode.NoContent, cleared.status)
        assertTrue(buffer.after(-1).isEmpty())
    }

    @Test
    fun `POST logs request-logging toggles runtime request tracing and blocks cross-site calls`() = testApplication {
        val buffer = LogBuffer()
        val toggle = RequestTraceToggle(initial = false)

        application {
            install(ContentNegotiation) { json() }
            routing {
                LogRoutes(
                    logs = buffer,
                    requestTrace = toggle,
                ).mount(this)
            }
        }

        val crossSite = client.post("/logs/request-logging") {
            header(
                key = HttpHeaders.Host,
                value = "localhost",
            )
            header(
                key = HttpHeaders.Origin,
                value = "https://evil.example",
            )
            contentType(ContentType.Application.Json)
            setBody("""{"enabled":true}""")
        }
        assertEquals(HttpStatusCode.Forbidden, crossSite.status)
        assertFalse(toggle.enabled)

        val enabled = client.post("/logs/request-logging") {
            header(
                key = HttpHeaders.Host,
                value = "localhost",
            )
            header(
                key = HttpHeaders.Origin,
                value = "http://localhost",
            )
            contentType(ContentType.Application.Json)
            setBody("""{"enabled":true}""")
        }
        assertEquals(HttpStatusCode.OK, enabled.status)
        assertEquals("""{"enabled":true}""", enabled.bodyAsText())
        assertTrue(toggle.enabled)

        val htmlAfterEnable = client.get("/logs") {
            header(
                key = HttpHeaders.Accept,
                value = "text/html",
            )
        }.bodyAsText()
        assertTrue("""id="toggle-request-logging" autocomplete="off" checked="checked"""" in htmlAfterEnable)

        val disabled = client.post("/logs/request-logging") {
            header(
                key = HttpHeaders.Host,
                value = "localhost",
            )
            header(
                key = HttpHeaders.Origin,
                value = "http://localhost",
            )
            contentType(ContentType.Application.Json)
            setBody("""{"enabled":false}""")
        }
        assertEquals(HttpStatusCode.OK, disabled.status)
        assertEquals("""{"enabled":false}""", disabled.bodyAsText())
        assertFalse(toggle.enabled)
    }
}
