package nzbcast.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import nzbcast.server.access.Access
import kotlin.test.Test
import kotlin.test.assertEquals

class HealthTest {
    @Test
    fun `health says unconfigured until every required value is set`() = testApplication {
        val settings = Settings.fromEnvironment(mapOf("HOME" to "/nonexistent", "TMDB_READ_TOKEN" to "token"))
        val fixedBootId = "boot-test-123"
        // Routes inject lazily, so /health needs no bindings.
        application {
            configureServer(
                dependencies = org.koin.dsl.module {},
                settings = settings,
                access = Access(
                    password = null,
                    secret = ByteArray(32),
                ),
                bootId = fixedBootId,
            )
        }
        val response = client.get("/health")
        assertEquals(
            expected = "unconfigured",
            actual = response.bodyAsText(),
        )
        assertEquals(
            expected = fixedBootId,
            actual = response.headers[HEADER_BOOT_ID],
        )
        assertEquals(
            expected = listOf(
                "NEWZNAB_URL",
                "NEWZNAB_API_KEY",
                "USENET_HOST",
            ),
            actual = settings.missing,
        )
    }
}
