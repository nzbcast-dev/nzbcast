package nzbcast.server.settings.page

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span
import nzbcast.server.playback.BlockUsageSnapshot
import nzbcast.server.playback.formatBlockBytes
import nzbcast.server.settings.ROUTE_RESET_FAILED
import nzbcast.server.settings.form.BlockFormRow
import nzbcast.server.settings.form.IndexerFormRow
import nzbcast.server.sources.IndexerStatus

internal fun FlowContent.telemetryStrip(
    missing: List<String>,
    savedBanner: Boolean,
    indexers: List<IndexerFormRow>,
    indexerStatuses: Map<Int, IndexerStatus>,
    blocks: List<BlockFormRow>,
    blockUsage: Map<Int, BlockUsageSnapshot>,
    maintenance: MaintenanceState,
) {
    val isReady = missing.isEmpty()
    val statusValue = when {
        savedBanner -> "Restarting"
        isReady -> "Ready"
        else -> "Setup needed"
    }
    val statusSub = when {
        savedBanner -> "Applying saved settings"
        isReady -> "Configured"
        else -> "Missing: ${missing.joinToString(", ")}"
    }
    val statusDot = if (savedBanner || isReady) {
        SettingsHtml.Css.STATUS_DOT
    } else {
        SettingsHtml.Css.STATUS_DOT_ERROR
    }
    val statusValueClass = if (isReady && !savedBanner) {
        SettingsHtml.Css.TELEMETRY_VALUE_OK
    } else {
        SettingsHtml.Css.TELEMETRY_VALUE
    }
    val enabledIndexers = indexers.count { (val enabled, val url) -> enabled && url.isNotBlank() }
    val failedIndexers = indexerStatuses.values.count { it is IndexerStatus.Failed }
    val workingIndexers = indexerStatuses.values.count { it is IndexerStatus.Working }
    val indexerDotClass = when {
        failedIndexers > 0 -> SettingsHtml.Css.STATUS_DOT_ERROR
        workingIndexers > 0 -> SettingsHtml.Css.STATUS_DOT
        else -> null
    }
    val indexerSub = when {
        failedIndexers > 0 -> formatCount(
            count = failedIndexers.toLong(),
            singular = "failed check",
        )
        workingIndexers > 0 -> "$workingIndexers connected"
        enabledIndexers == 0 -> "None enabled"
        else -> "Not checked yet"
    }

    val enabledBlocks = blocks.count { it.isActive }
    val hasBlockAtQuota = anyBlockQuotaReached(
        blocks = blocks,
        blockUsage = blockUsage,
    )
    val blockValue = if (enabledBlocks > 0) "$enabledBlocks active" else "None"
    val blockSub = formatBlockTelemetrySub(
        blocks = blocks,
        blockUsage = blockUsage,
    )
    val blockDotClass = if (hasBlockAtQuota) SettingsHtml.Css.STATUS_DOT_ERROR else null

    val totalMarked = maintenance.failedReleaseCount +
        maintenance.unavailableTitleCount +
        maintenance.hiddenPlayabilityCount
    val markedSub = "${maintenance.failedReleaseCount} failed, " +
        "${maintenance.unavailableTitleCount} unavailable, " +
        "${maintenance.hiddenPlayabilityCount} hidden"

    div(SettingsHtml.Css.TELEMETRY_STRIP) {
        attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.GROUP
        attributes[SettingsHtml.Attr.ARIA_LABEL] = "Server status summary"

        telemetryCard(
            label = "Server status",
            value = statusValue,
            sub = statusSub,
            dotClass = statusDot,
            valueClass = statusValueClass,
        )
        telemetryCard(
            label = "Indexers",
            value = "$enabledIndexers enabled",
            sub = indexerSub,
            dotClass = indexerDotClass,
        )
        telemetryCard(
            label = "Block fallback",
            value = blockValue,
            sub = blockSub,
            dotClass = blockDotClass,
            dotId = SettingsHtml.Id.TELEMETRY_BLOCK_DOT,
            subId = SettingsHtml.Id.TELEMETRY_BLOCK_SUB,
        )
        failedTelemetryCard(
            totalMarked = totalMarked,
            markedSub = markedSub,
        )
    }
}

private fun FlowContent.failedTelemetryCard(
    totalMarked: Long,
    markedSub: String,
) {
    div(SettingsHtml.Css.TELEMETRY_CARD_ROW) {
        div(SettingsHtml.Css.TELEMETRY_CARD_BODY) {
            div(SettingsHtml.Css.TELEMETRY_LABEL) {
                span { +"Failed / hidden" }
            }
            div(SettingsHtml.Css.TELEMETRY_VALUE) {
                id = SettingsHtml.Id.TELEMETRY_FAILED_VALUE
                +"$totalMarked marked"
            }
            div(SettingsHtml.Css.TELEMETRY_SUB) {
                id = SettingsHtml.Id.TELEMETRY_FAILED_SUB
                +markedSub
            }
        }
        button(
            classes = SettingsHtml.Css.BUTTON_SECONDARY,
            type = ButtonType.button,
        ) {
            id = SettingsHtml.Id.QUICK_RESET_FAILED
            attributes[SettingsHtml.Attr.DATA_RESET_FAILED] = ROUTE_RESET_FAILED
            attributes[SettingsHtml.Attr.ARIA_LABEL] = "Clear failed, unavailable, and hidden titles"
            disabled = totalMarked == 0L
            +"Clear"
        }
    }
}

private fun FlowContent.telemetryCard(
    label: String,
    value: String,
    sub: String,
    dotClass: String? = null,
    dotId: String? = null,
    valueClass: String = SettingsHtml.Css.TELEMETRY_VALUE,
    subId: String? = null,
) {
    div(SettingsHtml.Css.TELEMETRY_CARD) {
        div(SettingsHtml.Css.TELEMETRY_LABEL) {
            span { +label }
            if (dotClass != null || dotId != null) {
                span(dotClass) {
                    dotId?.let { id = it }
                    if (dotClass == null) attributes[SettingsHtml.Attr.HIDDEN] = ""
                }
            }
        }
        div(valueClass) {
            +value
        }
        div(SettingsHtml.Css.TELEMETRY_SUB) {
            subId?.let { id = it }
            +sub
        }
    }
}

internal fun anyBlockQuotaReached(
    blocks: List<BlockFormRow>,
    blockUsage: Map<Int, BlockUsageSnapshot>,
): Boolean = blocks.any { row ->
    row.isActive && blockUsage[row.slot]?.quotaReached == true
}

internal fun formatBlockTelemetrySub(
    blocks: List<BlockFormRow>,
    blockUsage: Map<Int, BlockUsageSnapshot>,
): String {
    val enabledRows = blocks.filter { it.isActive }
    if (enabledRows.isEmpty()) return "Optional backup servers"

    val quotaReachedCount = enabledRows.count { blockUsage[it.slot]?.quotaReached == true }
    if (quotaReachedCount > 0) {
        val blocksText = formatCount(
            count = quotaReachedCount.toLong(),
            singular = "block",
        )
        return "$blocksText at quota"
    }

    val totalArticles = enabledRows.sumOf { blockUsage[it.slot]?.articles ?: 0L }
    val totalBytes = enabledRows.sumOf { blockUsage[it.slot]?.bytes ?: 0L }
    val articlesText = formatCount(
        count = totalArticles,
        singular = "article",
    )

    return "${formatBlockBytes(totalBytes)} ($articlesText) used"
}
