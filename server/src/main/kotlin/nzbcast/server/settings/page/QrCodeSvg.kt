package nzbcast.server.settings.page

import io.nayuki.qrcodegen.QrCode

private const val SVG_NAMESPACE = "http://www.w3.org/2000/svg"
private const val QUIET_ZONE_MODULES = 4
private const val LIGHT_COLOR = "#ffffff"
private const val DARK_COLOR = "#000000"

/**
 * Encodes [content] as a self-contained decorative inline SVG QR code with a white quiet zone so phone cameras can
 * scan it reliably against the dark settings theme.
 */
internal fun qrCodeSvg(content: String): String {
    val qrCode = QrCode.encodeText(
        content,
        QrCode.Ecc.MEDIUM,
    )
    val totalSize = qrCode.size + QUIET_ZONE_MODULES * 2

    val pathData = buildString {
        for (row in 0 until qrCode.size) {
            for (column in 0 until qrCode.size) {
                if (qrCode.getModule(column, row)) {
                    append('M')
                    append(column + QUIET_ZONE_MODULES)
                    append(',')
                    append(row + QUIET_ZONE_MODULES)
                    append("h1v1h-1z")
                }
            }
        }
    }

    return """<svg xmlns="$SVG_NAMESPACE" viewBox="0 0 $totalSize $totalSize" """ +
        """aria-hidden="true" shape-rendering="crispEdges">""" +
        """<rect width="100%" height="100%" fill="$LIGHT_COLOR"/>""" +
        """<path d="$pathData" fill="$DARK_COLOR"/></svg>"""
}
