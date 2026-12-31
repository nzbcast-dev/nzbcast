package nzbcast.server.settings.page

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatsChartSvgTest {
    @Test
    fun `niceChartCeiling snaps peaks to clean 1-2-5 multiples and defaults to 1 MB per second when idle`() {
        assertEquals(
            expected = 1_000_000L,
            actual = niceChartCeiling(0L),
        )
        assertEquals(
            expected = 10_000L,
            actual = niceChartCeiling(4_200L),
        )
        assertEquals(
            expected = 200_000L,
            actual = niceChartCeiling(150_000L),
        )
        assertEquals(
            expected = 5_000_000L,
            actual = niceChartCeiling(4_200_000L),
        )
        assertEquals(
            expected = 20_000_000L,
            actual = niceChartCeiling(12_500_000L),
        )
        assertEquals(
            expected = 100_000_000L,
            actual = niceChartCeiling(65_000_000L),
        )
    }

    @Test
    fun `polylinePoints and areaPoints map values onto the plot bounds`() {
        val line = polylinePoints(
            values = listOf(0L, 50L, 100L),
            ceiling = 100L,
            width = 100,
            height = 110,
            padTop = 5,
            padBottom = 5,
        )
        assertEquals(
            expected = "0.0,105.0 50.0,55.0 100.0,5.0",
            actual = line,
        )

        val area = areaPoints(
            polyline = line,
            width = 100,
            height = 110,
            padBottom = 5,
        )
        assertEquals(
            expected = "0.0,105.0 0.0,105.0 50.0,55.0 100.0,5.0 100.0,105.0",
            actual = area,
        )
    }

    @Test
    fun `networkActivityChartSvg and poolSparklineSvg include expected element hooks and error state`() {
        val mainSvg = networkActivityChartSvg(
            usenetSeries = listOf(0L, 2_000_000L),
            streamSeries = listOf(0L, 1_000_000L),
            ceiling = 2_000_000L,
        )
        assertTrue("""id="$ID_STATS_CHART_USENET_AREA"""" in mainSvg)
        assertTrue("""id="$ID_STATS_CHART_USENET_LINE"""" in mainSvg)
        assertTrue("""id="$ID_STATS_CHART_STREAM_LINE"""" in mainSvg)

        val normalSparkline = poolSparklineSvg(
            series = listOf(0L, 500_000L),
            ceiling = 1_000_000L,
            quotaReached = false,
        )
        assertTrue("""class="stats-sparkline-line"""" in normalSparkline)

        val cappedSparkline = poolSparklineSvg(
            series = listOf(0L, 500_000L),
            ceiling = 1_000_000L,
            quotaReached = true,
        )
        assertTrue("""class="stats-sparkline-line is-error"""" in cappedSparkline)
    }
}
