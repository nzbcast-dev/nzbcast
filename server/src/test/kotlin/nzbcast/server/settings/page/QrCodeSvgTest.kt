package nzbcast.server.settings.page

import kotlin.test.Test
import kotlin.test.assertTrue

class QrCodeSvgTest {
    @Test
    fun `renders self-contained decorative svg with white background and dark path`() {
        val svg = qrCodeSvg(content = "http://192.168.1.50:8700/settings")

        assertTrue(svg.startsWith("<svg "))
        assertTrue(svg.endsWith("</svg>"))
        assertTrue("""xmlns="http://www.w3.org/2000/svg"""" in svg)
        assertTrue("""aria-hidden="true"""" in svg)
        assertTrue("""shape-rendering="crispEdges"""" in svg)
        assertTrue("""<rect width="100%" height="100%" fill="#ffffff"/>""" in svg)
        assertTrue("""<path d="M4,4h1v1h-1z""" in svg)
    }
}
