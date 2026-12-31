package nzbcast.server.settings.page

import java.util.Locale

internal const val MAIN_CHART_WIDTH = 600
internal const val MAIN_CHART_HEIGHT = 128
internal const val MAIN_CHART_PAD_TOP = 6
internal const val MAIN_CHART_PAD_BOTTOM = 4

internal const val SPARKLINE_WIDTH = 240
internal const val SPARKLINE_HEIGHT = 36
internal const val SPARKLINE_PAD_TOP = 4
internal const val SPARKLINE_PAD_BOTTOM = 3

internal const val ID_STATS_CHART_USENET_AREA = "stats-chart-usenet-area"
internal const val ID_STATS_CHART_USENET_LINE = "stats-chart-usenet-line"
internal const val ID_STATS_CHART_STREAM_LINE = "stats-chart-stream-line"

private const val ID_STATS_CHART_GRADIENT = "stats-chart-usenet-gradient"
private const val IDLE_SCALE_BYTES_PER_SECOND = 1_000_000L
private const val MIN_ACTIVE_SCALE_BYTES_PER_SECOND = 10_000L
private const val SCALE_STEP_BASE = 10L
private val SCALE_FACTORS = listOf(1L, 2L, 5L)
private const val GRID_QUARTER = 0.25
private const val GRID_HALF = 0.5
private const val GRID_THREE_QUARTERS = 0.75

/**
 * Picks a clean rounded chart ceiling in bytes/sec (1, 2, 5, or 10 times a power of ten) so the Y-axis stays steady
 * instead of jumping on every poll. Returns 1 MB/s when idle.
 */
internal fun niceChartCeiling(peak: Long): Long {
    if (peak <= 0L) return IDLE_SCALE_BYTES_PER_SECOND

    val target = maxOf(
        peak,
        MIN_ACTIVE_SCALE_BYTES_PER_SECOND,
    )
    var magnitude = 1L
    while (magnitude <= Long.MAX_VALUE / SCALE_STEP_BASE && magnitude * SCALE_STEP_BASE < target) {
        magnitude *= SCALE_STEP_BASE
    }

    val factor = SCALE_FACTORS.firstOrNull { target <= magnitude * it } ?: SCALE_STEP_BASE
    return magnitude * factor
}

/** Builds an inline SVG network activity graph plotting Usenet download and stream output throughput over time. */
internal fun networkActivityChartSvg(
    usenetSeries: List<Long>,
    streamSeries: List<Long>,
    ceiling: Long,
): String {
    val usenetLine = polylinePoints(
        values = usenetSeries,
        ceiling = ceiling,
        width = MAIN_CHART_WIDTH,
        height = MAIN_CHART_HEIGHT,
        padTop = MAIN_CHART_PAD_TOP,
        padBottom = MAIN_CHART_PAD_BOTTOM,
    )
    val usenetArea = areaPoints(
        polyline = usenetLine,
        width = MAIN_CHART_WIDTH,
        height = MAIN_CHART_HEIGHT,
        padBottom = MAIN_CHART_PAD_BOTTOM,
    )
    val streamLine = polylinePoints(
        values = streamSeries,
        ceiling = ceiling,
        width = MAIN_CHART_WIDTH,
        height = MAIN_CHART_HEIGHT,
        padTop = MAIN_CHART_PAD_TOP,
        padBottom = MAIN_CHART_PAD_BOTTOM,
    )

    val plotHeight = (MAIN_CHART_HEIGHT - MAIN_CHART_PAD_TOP - MAIN_CHART_PAD_BOTTOM).toDouble()
    val gridLines = listOf(
        GRID_QUARTER,
        GRID_HALF,
        GRID_THREE_QUARTERS,
    ).joinToString("") { fraction ->
        val y = formatCoordinate(MAIN_CHART_PAD_TOP + plotHeight * fraction)
        """<line class="stats-chart-grid" x1="0" y1="$y" x2="$MAIN_CHART_WIDTH" y2="$y"/>"""
    }

    return buildString {
        append("""<svg class="stats-chart-svg" viewBox="0 0 $MAIN_CHART_WIDTH $MAIN_CHART_HEIGHT" """)
        append("""preserveAspectRatio="none" role="img" aria-label="Network activity over the last 2 minutes">""")
        append("""<defs><linearGradient id="$ID_STATS_CHART_GRADIENT" x1="0" y1="0" x2="0" y2="1">""")
        append("""<stop offset="0%" stop-color="var(--accent)" stop-opacity="0.30"/>""")
        append("""<stop offset="100%" stop-color="var(--accent)" stop-opacity="0.02"/>""")
        append("""</linearGradient></defs>""")
        append(gridLines)
        append("""<polygon id="$ID_STATS_CHART_USENET_AREA" """)
        append("""points="$usenetArea" fill="url(#$ID_STATS_CHART_GRADIENT)"/>""")
        append("""<polyline id="$ID_STATS_CHART_USENET_LINE" class="stats-chart-line is-usenet" """)
        append("""points="$usenetLine"/>""")
        append("""<polyline id="$ID_STATS_CHART_STREAM_LINE" class="stats-chart-line is-stream" """)
        append("""points="$streamLine"/>""")
        append("</svg>")
    }
}

/** Builds a compact inline SVG throughput sparkline for a single Usenet server pool. */
internal fun poolSparklineSvg(
    series: List<Long>,
    ceiling: Long,
    quotaReached: Boolean,
): String {
    val line = polylinePoints(
        values = series,
        ceiling = ceiling,
        width = SPARKLINE_WIDTH,
        height = SPARKLINE_HEIGHT,
        padTop = SPARKLINE_PAD_TOP,
        padBottom = SPARKLINE_PAD_BOTTOM,
    )
    val area = areaPoints(
        polyline = line,
        width = SPARKLINE_WIDTH,
        height = SPARKLINE_HEIGHT,
        padBottom = SPARKLINE_PAD_BOTTOM,
    )
    val midY = formatCoordinate(
        SPARKLINE_PAD_TOP + (SPARKLINE_HEIGHT - SPARKLINE_PAD_TOP - SPARKLINE_PAD_BOTTOM) * GRID_HALF,
    )
    val errorSuffix = if (quotaReached) " is-error" else ""

    return buildString {
        append("""<svg class="stats-sparkline-svg" viewBox="0 0 $SPARKLINE_WIDTH $SPARKLINE_HEIGHT" """)
        append("""preserveAspectRatio="none" aria-hidden="true">""")
        append("""<line class="stats-chart-grid" x1="0" y1="$midY" x2="$SPARKLINE_WIDTH" y2="$midY"/>""")
        append("""<polygon class="stats-sparkline-area$errorSuffix" points="$area"/>""")
        append("""<polyline class="stats-sparkline-line$errorSuffix" points="$line"/>""")
        append("</svg>")
    }
}

internal fun polylinePoints(
    values: List<Long>,
    ceiling: Long,
    width: Int,
    height: Int,
    padTop: Int,
    padBottom: Int,
): String {
    val bottomY = (height - padBottom).toDouble()
    val plotHeight = (height - padTop - padBottom).toDouble()
    val safeCeiling = ceiling.coerceAtLeast(1L).toDouble()

    fun yFor(value: Long): String {
        val ratio = (value.coerceAtLeast(0L).toDouble() / safeCeiling).coerceIn(0.0, 1.0)
        return formatCoordinate(bottomY - ratio * plotHeight)
    }

    if (values.isEmpty()) {
        val y = formatCoordinate(bottomY)
        return "0.0,$y ${formatCoordinate(width.toDouble())},$y"
    }
    if (values.size == 1) {
        val y = yFor(values.first())
        return "0.0,$y ${formatCoordinate(width.toDouble())},$y"
    }

    val lastIndex = (values.size - 1).toDouble()
    return values.indices.joinToString(" ") { index ->
        val x = (index.toDouble() * width) / lastIndex
        "${formatCoordinate(x)},${yFor(values[index])}"
    }
}

internal fun areaPoints(
    polyline: String,
    width: Int,
    height: Int,
    padBottom: Int,
): String {
    val bottomY = formatCoordinate((height - padBottom).toDouble())
    return "0.0,$bottomY $polyline ${formatCoordinate(width.toDouble())},$bottomY"
}

private fun formatCoordinate(value: Double): String = String.format(
    Locale.ROOT,
    "%.1f",
    value,
)
