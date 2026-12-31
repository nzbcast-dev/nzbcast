package nzbcast.server.settings.page

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.unsafe
import nzbcast.server.logs.liveStatusRow
import nzbcast.server.playback.formatBlockBytes
import nzbcast.server.stats.ActivityHistory
import nzbcast.server.stats.IndexerHealth
import nzbcast.server.stats.IndexerStats
import nzbcast.server.stats.LibraryStats
import nzbcast.server.stats.PlaybackStats
import nzbcast.server.stats.ROUTE_STATS
import nzbcast.server.stats.SearchStats
import nzbcast.server.stats.ServerStatsSnapshot
import nzbcast.server.stats.StreamStats
import nzbcast.server.stats.UsenetPoolStats
import nzbcast.server.ui.loadTextResource
import java.util.Locale

private const val STATS_SCRIPT_RESOURCE = "stats/stats.js"
private const val META_SEPARATOR = " \u00B7 "
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_DAY = 86_400L
private const val MILLIS_PER_SECOND = 1_000.0
private const val PERCENT_SCALE = 100

private const val ID_STATS_PANEL = "stats-panel"
private const val ID_STATS_BADGE = "stats-badge"
private const val ID_STATS_BADGE_LABEL = "stats-badge-label"
private const val ID_STATS_RUNTIME = "stats-runtime"
private const val ID_STATS_PAUSE = "stats-pause"
private const val ID_STATS_SUMMARY_STREAMS_VALUE = "stats-summary-streams-value"
private const val ID_STATS_SUMMARY_STREAMS_SUB = "stats-summary-streams-sub"
private const val ID_STATS_SUMMARY_NNTP_VALUE = "stats-summary-nntp-value"
private const val ID_STATS_SUMMARY_NNTP_SUB = "stats-summary-nntp-sub"
private const val ID_STATS_SUMMARY_BYTES_VALUE = "stats-summary-bytes-value"
private const val ID_STATS_SUMMARY_BYTES_SUB = "stats-summary-bytes-sub"
private const val ID_STATS_SUMMARY_SEARCH_VALUE = "stats-summary-search-value"
private const val ID_STATS_SUMMARY_SEARCH_SUB = "stats-summary-search-sub"
private const val ID_STATS_CHART_USENET_RATE = "stats-chart-usenet-rate"
private const val ID_STATS_CHART_STREAM_RATE = "stats-chart-stream-rate"
private const val ID_STATS_CHART_SCALE = "stats-chart-scale"
private const val ID_STATS_POOLS = "stats-pools"
private const val ID_STATS_STREAMS = "stats-streams"
private const val ID_STATS_INDEXERS = "stats-indexers"
private const val ID_STATS_LIBRARY = "stats-library"

private const val ATTR_DATA_STATS_URL = "data-stats-url"

private const val CSS_STATS_CARD = "stats-card"
private const val CSS_STATS_SUMMARY_GRID = "stats-summary-grid"
private const val CSS_STATS_CHART_BOX = "stats-chart-box"
private const val CSS_STATS_CHART_META = "stats-chart-meta"
private const val CSS_STATS_CHART_LEGEND = "stats-chart-legend"
private const val CSS_STATS_LEGEND_ITEM = "stats-legend-item"
private const val CSS_STATS_LEGEND_SWATCH_USENET = "stats-legend-swatch is-usenet"
private const val CSS_STATS_LEGEND_SWATCH_STREAM = "stats-legend-swatch is-stream"
private const val CSS_STATS_CHART_SCALE = "stats-chart-scale"
private const val CSS_STATS_CHART_AXIS = "stats-chart-axis"
private const val CSS_STATS_SPARKLINE = "stats-sparkline"
private const val CSS_STATS_SPARKLINE_SCALE = "stats-sparkline-scale"
private const val CSS_STATS_ROW_MAIN = "stats-row-main"
private const val CSS_STATS_ROW_TITLE = "stats-row-title"
private const val CSS_STATS_ROW_META = "stats-row-meta"
private const val CSS_STATS_ROW_RIGHT = "stats-row-right"
private const val CSS_STATS_PILL = "stats-pill"
private const val CSS_STATS_PILL_OK = "$CSS_STATS_PILL is-ok"
private const val CSS_STATS_PILL_ERROR = "$CSS_STATS_PILL is-error"
private const val CSS_STATS_CHIPS = "stats-chips"
private const val CSS_STATS_CHIP = "stats-chip"
private const val CSS_STATS_CHIP_LABEL = "stats-chip-label"
private const val CSS_STATS_CHIP_VALUE = "stats-chip-value"
private const val CSS_STATS_EMPTY = "stats-empty"

/** Vanilla JavaScript for live 2s polling of the integrated `/settings#stats` dashboard card. */
internal val STATS_SCRIPT: String by lazy {
    loadTextResource(STATS_SCRIPT_RESOURCE)
}

internal fun FlowContent.statsPanel(snapshot: ServerStatsSnapshot) {
    section(SettingsHtml.Css.SETTINGS_CARD) {
        id = SettingsSection.STATS.id
        div {
            id = ID_STATS_PANEL
            attributes[ATTR_DATA_STATS_URL] = ROUTE_STATS

            statsHeader(snapshot)
            statsSummary(snapshot)

            div(SettingsHtml.Css.SUBSECTION) {
                h3 { +"Network activity" }
                renderActivityChart(snapshot.activity)
            }

            div(SettingsHtml.Css.SUBSECTION) {
                h3 { +"Usenet servers" }
                div(SettingsHtml.Css.LOCK_LIST) {
                    id = ID_STATS_POOLS
                    renderUsenetPools(snapshot.usenetPools)
                }
            }

            div(SettingsHtml.Css.SUBSECTION) {
                h3 { +"Active & recent streams" }
                div(SettingsHtml.Css.LOCK_LIST) {
                    id = ID_STATS_STREAMS
                    renderStreams(snapshot.playback.recentStreams)
                }
            }

            div(SettingsHtml.Css.SUBSECTION) {
                h3 { +"Indexers & search" }
                div(SettingsHtml.Css.LOCK_LIST) {
                    id = ID_STATS_INDEXERS
                    renderIndexers(snapshot.search.indexers)
                }
            }

            div(SettingsHtml.Css.SUBSECTION) {
                h3 { +"Library & playback" }
                div(CSS_STATS_CHIPS) {
                    id = ID_STATS_LIBRARY
                    renderLibraryChips(
                        playback = snapshot.playback,
                        library = snapshot.library,
                    )
                }
            }
        }
    }
}

private fun FlowContent.statsHeader(snapshot: ServerStatsSnapshot) {
    div(SettingsHtml.Css.SECTION_HEAD) {
        div {
            h2 { +"Stats" }
            liveStatusRow(
                badgeId = ID_STATS_BADGE,
                labelId = ID_STATS_BADGE_LABEL,
                statusId = ID_STATS_RUNTIME,
                statusText = formatRuntimeSummary(snapshot),
            )
        }
        div(SettingsHtml.Css.HEADER_LINKS) {
            button(
                classes = SettingsHtml.Css.BUTTON_ACCENT,
                type = ButtonType.button,
            ) {
                id = ID_STATS_PAUSE
                +"Pause"
            }
        }
    }
}

private fun FlowContent.statsSummary(snapshot: ServerStatsSnapshot) {
    val openConnections = snapshot.usenetPools.sumOf { it.openConnections }
    val activeConnections = snapshot.usenetPools.sumOf { it.activeConnections }
    val maxConnections = snapshot.usenetPools.sumOf { it.maxConnections }
    val totalBytes = snapshot.usenetPools.sumOf { it.bytesSinceStart }
    val totalArticles = snapshot.usenetPools.sumOf { it.articlesSinceStart }

    div(CSS_STATS_SUMMARY_GRID) {
        summaryCard(
            label = "Active streams",
            valueId = ID_STATS_SUMMARY_STREAMS_VALUE,
            value = formatActiveStreams(snapshot.runtime.activeStreamCount),
            subId = ID_STATS_SUMMARY_STREAMS_SUB,
            sub = formatSpeed(snapshot.runtime.aggregateBytesPerSecond),
        )
        summaryCard(
            label = "Usenet connections",
            valueId = ID_STATS_SUMMARY_NNTP_VALUE,
            value = "$openConnections / $maxConnections open",
            subId = ID_STATS_SUMMARY_NNTP_SUB,
            sub = "$activeConnections in use",
        )
        summaryCard(
            label = "Downloaded since start",
            valueId = ID_STATS_SUMMARY_BYTES_VALUE,
            value = formatBlockBytes(totalBytes),
            subId = ID_STATS_SUMMARY_BYTES_SUB,
            sub = formatCount(
                count = totalArticles,
                singular = "article",
            ),
        )
        summaryCard(
            label = "Search & open",
            valueId = ID_STATS_SUMMARY_SEARCH_VALUE,
            value = formatCacheHitRate(snapshot.search),
            subId = ID_STATS_SUMMARY_SEARCH_SUB,
            sub = "Average open time ${formatDurationMs(snapshot.playback.averageOpenMs)}",
        )
    }
}

private fun FlowContent.summaryCard(
    label: String,
    valueId: String,
    value: String,
    subId: String,
    sub: String,
) {
    div("${SettingsHtml.Css.TELEMETRY_CARD} $CSS_STATS_CARD") {
        div(SettingsHtml.Css.TELEMETRY_LABEL) { +label }
        div(SettingsHtml.Css.TELEMETRY_VALUE) {
            id = valueId
            +value
        }
        div(SettingsHtml.Css.TELEMETRY_SUB) {
            id = subId
            +sub
        }
    }
}

private fun FlowContent.renderActivityChart(activity: ActivityHistory) {
    val peak = maxOf(
        activity.usenetBytesPerSecond.maxOrNull() ?: 0L,
        activity.streamBytesPerSecond.maxOrNull() ?: 0L,
    )
    val ceiling = niceChartCeiling(peak)
    val currentUsenet = activity.usenetBytesPerSecond.lastOrNull() ?: 0L
    val currentStream = activity.streamBytesPerSecond.lastOrNull() ?: 0L
    val svg = networkActivityChartSvg(
        usenetSeries = activity.usenetBytesPerSecond,
        streamSeries = activity.streamBytesPerSecond,
        ceiling = ceiling,
    )

    div(CSS_STATS_CHART_BOX) {
        div(CSS_STATS_CHART_META) {
            div(CSS_STATS_CHART_LEGEND) {
                span(CSS_STATS_LEGEND_ITEM) {
                    span(CSS_STATS_LEGEND_SWATCH_USENET)
                    +"Usenet download "
                    strong {
                        id = ID_STATS_CHART_USENET_RATE
                        +formatSpeed(currentUsenet)
                    }
                }
                span(CSS_STATS_LEGEND_ITEM) {
                    span(CSS_STATS_LEGEND_SWATCH_STREAM)
                    +"Stream output "
                    strong {
                        id = ID_STATS_CHART_STREAM_RATE
                        +formatSpeed(currentStream)
                    }
                }
            }
            span(CSS_STATS_CHART_SCALE) {
                id = ID_STATS_CHART_SCALE
                +"Scale ${formatSpeed(ceiling)}"
            }
        }
        unsafe { raw(svg) }
        div(CSS_STATS_CHART_AXIS) {
            span { +"-2m" }
            span { +"-1m" }
            span { +"Now" }
        }
    }
}

private fun FlowContent.renderUsenetPools(pools: List<UsenetPoolStats>) {
    if (pools.isEmpty()) {
        p(CSS_STATS_EMPTY) { +"No Usenet servers configured." }
        return
    }

    for (pool in pools) {
        val articlesText = formatCount(
            count = pool.articles,
            singular = "article",
        )
        val quotaText = pool.quotaGb?.let { " / $it GB" }.orEmpty()
        val usageText = "${formatSpeed(pool.bytesPerSecond)}$META_SEPARATOR" +
            "${formatBlockBytes(pool.bytes)}$quotaText ($articlesText)"
        val ceiling = niceChartCeiling(pool.bytesPerSecondHistory.maxOrNull() ?: 0L)
        val sparklineSvg = poolSparklineSvg(
            series = pool.bytesPerSecondHistory,
            ceiling = ceiling,
            quotaReached = pool.quotaReached,
        )

        div(SettingsHtml.Css.LOCK_ROW) {
            div(CSS_STATS_ROW_MAIN) {
                div(CSS_STATS_ROW_TITLE) {
                    span(if (pool.quotaReached) CSS_STATS_PILL_ERROR else CSS_STATS_PILL_OK) {
                        +pool.label
                    }
                    span { +pool.host }
                }
                div(CSS_STATS_ROW_META) { +usageText }
                div(CSS_STATS_SPARKLINE) {
                    unsafe { raw(sparklineSvg) }
                    span(CSS_STATS_SPARKLINE_SCALE) { +formatSpeed(ceiling) }
                }
            }
            div(CSS_STATS_ROW_RIGHT) {
                span(CSS_STATS_PILL) {
                    +"${pool.openConnections} / ${pool.maxConnections} open"
                }
                span(CSS_STATS_ROW_META) { +"${pool.activeConnections} in use" }
            }
        }
    }
}

private fun FlowContent.renderStreams(streams: List<StreamStats>) {
    if (streams.isEmpty()) {
        p(CSS_STATS_EMPTY) { +"No streams played since server start." }
        return
    }

    for (stream in streams) {
        val sizePart = if (stream.sizeBytes > 0L) {
            "${formatBlockBytes(stream.bytesServed)} / ${formatBlockBytes(stream.sizeBytes)}"
        } else {
            formatBlockBytes(stream.bytesServed)
        }

        div(SettingsHtml.Css.LOCK_ROW) {
            div(CSS_STATS_ROW_MAIN) {
                div(CSS_STATS_ROW_TITLE) {
                    span(if (stream.active) CSS_STATS_PILL_OK else CSS_STATS_PILL) {
                        +(if (stream.active) "Active" else "Idle")
                    }
                    span { +stream.releaseName }
                }
                div(CSS_STATS_ROW_META) {
                    +"${stream.targetLabel}$META_SEPARATOR$sizePart"
                }
            }
            div(CSS_STATS_ROW_RIGHT) {
                span(CSS_STATS_PILL) { +formatSpeed(stream.bytesPerSecond) }
            }
        }
    }
}

private fun FlowContent.renderIndexers(indexers: List<IndexerStats>) {
    if (indexers.isEmpty()) {
        p(CSS_STATS_EMPTY) { +"No indexers configured." }
        return
    }

    for (indexer in indexers) {
        val [pillClass, statusLabel] = when (indexer.health) {
            IndexerHealth.WORKING -> CSS_STATS_PILL_OK to "Working"
            IndexerHealth.FAILED -> CSS_STATS_PILL_ERROR to (indexer.failureReason ?: "Failed")
            IndexerHealth.UNCHECKED -> CSS_STATS_PILL to "Not checked"
        }
        val queryMeta = buildString {
            append(
                formatCount(
                    count = indexer.queries,
                    singular = "query",
                    plural = "queries",
                ),
            )
            if (indexer.failures > 0L) {
                append(META_SEPARATOR)
                append(
                    formatCount(
                        count = indexer.failures,
                        singular = "failure",
                    ),
                )
            }
            if (indexer.queries > 0L) {
                append("${META_SEPARATOR}average ")
                append(formatDurationMs(indexer.averageLatencyMs))
            }
        }

        div(SettingsHtml.Css.LOCK_ROW) {
            div(CSS_STATS_ROW_MAIN) {
                div(CSS_STATS_ROW_TITLE) {
                    span(SettingsHtml.Css.PRIORITY_BADGE) { +"#${indexer.slot}" }
                    span { +indexer.name }
                }
                div(CSS_STATS_ROW_META) { +queryMeta }
            }
            div(CSS_STATS_ROW_RIGHT) {
                span(pillClass) { +statusLabel }
            }
        }
    }
}

private fun FlowContent.renderLibraryChips(
    playback: PlaybackStats,
    library: LibraryStats,
) {
    val chips = listOf(
        "Releases opened" to playback.openedCount.toString(),
        "Plays failed" to playback.failedCount.toString(),
        "Dead releases skipped" to playback.deadReleasesSkipped.toString(),
        "My List" to library.myListCount.toString(),
        "Continue watching" to library.continueWatchingCount.toString(),
        "Failed releases" to library.failedReleases.toString(),
        "Unavailable titles" to library.unavailableTitles.toString(),
        "Hidden titles" to library.hiddenTitles.toString(),
        "Release group locks" to library.releaseGroupLocks.toString(),
        "Series track preferences" to library.trackSelections.toString(),
    )

    for ([label, value] in chips) {
        div(CSS_STATS_CHIP) {
            span(CSS_STATS_CHIP_LABEL) { +label }
            span(CSS_STATS_CHIP_VALUE) { +value }
        }
    }
}

private fun formatRuntimeSummary(snapshot: ServerStatsSnapshot): String {
    val uptime = formatUptime(snapshot.runtime.uptimeSeconds)
    val heapUsed = formatBlockBytes(snapshot.runtime.heapUsedBytes)
    val heapMax = formatBlockBytes(snapshot.runtime.heapMaxBytes)
    return "Uptime $uptime${META_SEPARATOR}Memory $heapUsed / $heapMax"
}

private fun formatActiveStreams(count: Int): String = if (count == 0) "Idle" else "$count active"

private fun formatCacheHitRate(search: SearchStats): String {
    if (search.totalRequests <= 0L) return "No searches"

    val percent = ((search.cacheHits * PERCENT_SCALE) / search.totalRequests).coerceIn(0L, PERCENT_SCALE.toLong())
    return "$percent% from cache"
}

private fun formatUptime(totalSeconds: Long): String {
    val days = totalSeconds / SECONDS_PER_DAY
    val hours = (totalSeconds % SECONDS_PER_DAY) / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE

    return when {
        days > 0L -> "${days}d ${hours}h"
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

private fun formatSpeed(bytesPerSecond: Long): String = "${formatBlockBytes(bytesPerSecond)}/s"

private fun formatDurationMs(durationMs: Long): String = when {
    durationMs <= 0L -> "0 ms"
    durationMs < MILLIS_PER_SECOND -> "$durationMs ms"
    else -> String.format(
        Locale.ROOT,
        "%.1fs",
        durationMs / MILLIS_PER_SECOND,
    )
}
