package nzbcast.server.access

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import nzbcast.server.Settings
import nzbcast.server.configureServer
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KnownHostsTest {
    @Test
    fun `a request naming another site's host is refused, its addresses and names are not`() = testApplication {
        val settings = Settings.fromEnvironment(
            mapOf(
                "HOME" to "/nonexistent",
                "NZBCAST_HOSTNAMES" to "box.tail1234.ts.net, media.example.com",
            ),
        )
        application {
            configureServer(
                dependencies = module {},
                settings = settings,
                access = Access(
                    password = null,
                    secret = ByteArray(32),
                ),
            )
        }
        suspend fun statusFor(host: String) = client.get("/health") { header(HttpHeaders.Host, host) }.status

        assertEquals(HttpStatusCode.Forbidden, statusFor("attacker.example"))
        listOf("localhost:8700", "192.168.1.20", "[fe80::1%25eth0]:8700", "box.tail1234.ts.net", "Media.Example.com")
            .forEach { assertEquals(HttpStatusCode.OK, statusFor(it), it) }
    }

    @Test
    fun `host names are matched whole, without their port`() {
        val names = setOf("nzbcast", "nzbcast.local")
        assertTrue(isKnownHost(host = "nzbcast.local:80", names = names))
        assertTrue(isKnownHost(host = "nzbcast.local.", names = names))
        assertFalse(isKnownHost(host = "nzbcast.local.attacker.example", names = names))
        assertFalse(isKnownHost(host = "1.2.3.4.attacker.example", names = names))
    }

    @Test
    fun `bracketed IPv6 host headers are accepted`() {
        val names = setOf("nzbcast")
        listOf(
            "[::1]",
            "[::1]:8700",
            "[FE80::1]",
            "[::ffff:192.0.2.1]",
            "[fe80::1%25eth0]:8700",
        ).forEach { host ->
            assertTrue(
                actual = isKnownHost(
                    host = host,
                    names = names,
                ),
                message = "Expected $host to be accepted",
            )
        }
    }

    @Test
    fun `malformed IPv4 and IPv6 host headers are rejected`() {
        val names = setOf("nzbcast")
        listOf(
            "999.999.999.999",
            "999.999.999.999:8700",
            "192.168.001.050",
            "[::::]",
            "[1.2.3.4]",
            "[::+1]",
            "[fe80::1/64]",
            "[::1]:badport",
            "[::1]:",
            "[::1]:+8700",
            "[::1]extra",
        ).forEach { badHost ->
            assertFalse(
                actual = isKnownHost(
                    host = badHost,
                    names = names,
                ),
                message = "Expected $badHost to be rejected",
            )
        }
    }
}
