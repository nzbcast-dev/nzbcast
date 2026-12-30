package nzbcast.server.settings.page

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span
import nzbcast.server.settings.form.BlockFormRow
import nzbcast.server.settings.form.IndexerFormRow
import nzbcast.server.sources.IndexerStatus

internal fun FlowContent.telemetryStrip(
    missing: List<String>,
    savedBanner: Boolean,
    indexers: List<IndexerFormRow>,
    indexerStatuses: Map<Int, IndexerStatus>,
    blocks: List<BlockFormRow>,
    blockArticleCounts: Map<Int, Long>,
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
    val enabledIndexers = indexers.count { it.enabled && it.url.isNotBlank() }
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

    val enabledBlocks = blocks.count { it.enabled && it.host.isNotBlank() }
    val totalFallbackArticles = blockArticleCounts.values.sum()
    val blockValue = if (enabledBlocks > 0) "$enabledBlocks active" else "None"
    val blockSub = if (enabledBlocks > 0) {
        "${formatCount(count = totalFallbackArticles, singular = "fallback article")} since restart"
    } else {
        "Optional backup servers"
    }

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
        )
        telemetryCard(
            label = "Failed / hidden",
            value = "$totalMarked marked",
            sub = markedSub,
            valueId = SettingsHtml.Id.TELEMETRY_FAILED_VALUE,
            subId = SettingsHtml.Id.TELEMETRY_FAILED_SUB,
        )
    }
}

private fun FlowContent.telemetryCard(
    label: String,
    value: String,
    sub: String,
    dotClass: String? = null,
    valueId: String? = null,
    subId: String? = null,
) {
    div(SettingsHtml.Css.TELEMETRY_CARD) {
        div(SettingsHtml.Css.TELEMETRY_LABEL) {
            span { +label }
            dotClass?.let { span(it) {} }
        }
        div(SettingsHtml.Css.TELEMETRY_VALUE) {
            valueId?.let { id = it }
            +value
        }
        div(SettingsHtml.Css.TELEMETRY_SUB) {
            subId?.let { id = it }
            +sub
        }
    }
}
