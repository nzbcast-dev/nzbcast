package nzbcast.server.settings

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SettingsUrlTest {
    @Test
    fun `keeps non-loopback mdns and ipv4 request hosts with scheme and settings path`() {
        val mdns = resolveUrl(
            requestHost = "nzbcast.local",
            fallbackHost = "192.168.1.50",
        )
        val mdnsWithPort = resolveUrl(
            requestHost = "nzbcast.local:8700",
            fallbackHost = "192.168.1.50",
        )
        val ipv4 = resolveUrl(
            requestHost = "192.168.1.42:8700",
            fallbackHost = "192.168.1.50",
        )

        assertEquals(
            expected = "http://nzbcast.local/settings",
            actual = mdns,
        )
        assertEquals(
            expected = "http://nzbcast.local:8700/settings",
            actual = mdnsWithPort,
        )
        assertEquals(
            expected = "http://192.168.1.42:8700/settings",
            actual = ipv4,
        )
    }

    @Test
    fun `keeps bracketed ipv6 host without port`() {
        val url = resolveUrl(
            requestHost = "[fd00::10]",
            fallbackHost = "192.168.1.50",
        )

        assertEquals(
            expected = "http://[fd00::10]/settings",
            actual = url,
        )
    }

    @Test
    fun `keeps https scheme when accessed through a reverse proxy`() {
        val scheme = resolveRequestScheme(
            forwardedProto = "https, http",
            localScheme = "http",
        )
        val url = resolveUrl(
            requestHost = "nzbcast.example.com",
            scheme = scheme,
        )

        assertEquals(
            expected = "https://nzbcast.example.com/settings",
            actual = url,
        )
    }

    @Test
    fun `prefers direct lan fallback over configured hostnames and forces http on default port`() {
        val url = resolveUrl(
            requestHost = "localhost:8443",
            scheme = "https",
            configuredHostNames = listOf("media.example.com"),
            fallbackHost = "nzbcast.local",
        )

        assertEquals(
            expected = "http://nzbcast.local:8700/settings",
            actual = url,
        )
    }

    @Test
    fun `falls back to configured hostname with request port when lan fallback is unavailable`() {
        val url = resolveUrl(
            requestHost = "localhost:9000",
            configuredHostNames = listOf("localhost", "box.local"),
        )

        assertEquals(
            expected = "http://box.local:9000/settings",
            actual = url,
        )
    }

    @Test
    fun `falls back to default port when loopback host omits port`() {
        val url = resolveUrl(
            requestHost = "localhost",
            fallbackHost = "nzbcast.local",
        )

        assertEquals(
            expected = "http://nzbcast.local:8700/settings",
            actual = url,
        )
    }

    @Test
    fun `falls back to lan host for loopback, unspecified, and link-local hosts`() {
        val unreachableHosts = listOf(
            "127.0.0.1:8700",
            "127.0.1.1:8700",
            "[::1]:8700",
            "sub.localhost:8700",
            "0.0.0.0:8700",
            "169.254.1.2:8700",
            "[::]:8700",
            "[fe80::1]:8700",
            "fe80::1%eth0",
        )
        for (host in unreachableHosts) {
            val url = resolveUrl(
                requestHost = host,
                fallbackHost = "nzbcast.local",
            )

            assertEquals(
                expected = "http://nzbcast.local:8700/settings",
                actual = url,
                message = host,
            )
        }
    }

    @Test
    fun `returns null when loopback request has no reachable fallback`() {
        val url = resolveUrl(
            requestHost = "localhost:8700",
            configuredHostNames = listOf("127.0.0.1", "0.0.0.0"),
        )

        assertNull(url)
    }

    @Test
    fun `omits default port on fallback authority`() {
        val url = resolveUrl(
            requestHost = "localhost",
            configuredHostNames = listOf("nzbcast.local"),
            defaultPort = 80,
        )

        assertEquals(
            expected = "http://nzbcast.local/settings",
            actual = url,
        )
    }

    @Test
    fun `brackets bare ipv6 fallback authority`() {
        val url = resolveUrl(
            requestHost = "[::1]:8700",
            fallbackHost = "fd00::10",
        )

        assertEquals(
            expected = "http://[fd00::10]:8700/settings",
            actual = url,
        )
    }

    @Test
    fun `ignores unsafe characters in host header and falls back`() {
        val url = resolveUrl(
            requestHost = "bad.example/evil",
            fallbackHost = "nzbcast.local",
        )

        assertEquals(
            expected = "http://nzbcast.local:8700/settings",
            actual = url,
        )
    }

    @Test
    fun `ignores container fallback for loopback requests and keeps mdns host`() {
        val loopbackInContainer = resolveUrl(
            requestHost = "localhost:8700",
            inContainer = true,
            fallbackHost = "172.18.0.2",
        )
        val mdnsInContainer = resolveUrl(
            requestHost = "nzbcast.local:8700",
            inContainer = true,
            fallbackHost = "172.18.0.2",
        )

        assertNull(loopbackInContainer)
        assertEquals(
            expected = "http://nzbcast.local:8700/settings",
            actual = mdnsInContainer,
        )
    }

    @Test
    fun `selects first site-local ipv4 address and skips loopback, link-local, and ipv6`() {
        val candidates = sequenceOf(
            InetAddress.getByName("127.0.0.1"),
            InetAddress.getByName("0.0.0.0"),
            InetAddress.getByName("169.254.1.2"),
            InetAddress.getByName("fd00::10"),
            InetAddress.getByName("192.168.1.42"),
            InetAddress.getByName("10.0.0.5"),
        )

        assertEquals(
            expected = "192.168.1.42",
            actual = selectLanIpv4Address(candidates),
        )
    }

    private fun resolveUrl(
        requestHost: String?,
        scheme: String = "http",
        configuredHostNames: List<String> = emptyList(),
        inContainer: Boolean = false,
        defaultPort: Int = 8700,
        fallbackHost: String? = null,
    ): String? = resolvePhoneSettingsUrl(
        requestHost = requestHost,
        scheme = scheme,
        configuredHostNames = configuredHostNames,
        inContainer = inContainer,
        defaultPort = defaultPort,
        fallbackHost = { fallbackHost },
    )
}
