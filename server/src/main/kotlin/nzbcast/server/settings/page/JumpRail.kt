package nzbcast.server.settings.page

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.nav
import kotlinx.html.span
import nzbcast.server.settings.form.SettingsValidationResult

private val LIVE_OPERATIONS = setOf(SettingsSection.STATS, SettingsSection.MAINTENANCE, SettingsSection.LOGS)

internal fun FlowContent.jumpRail(
    activeSection: SettingsSection,
    validation: SettingsValidationResult?,
    showStats: Boolean,
    showLogs: Boolean,
) {
    val visibleSections = SettingsSection.entries.filter { section ->
        when (section) {
            SettingsSection.STATS -> showStats
            SettingsSection.LOGS -> showLogs
            else -> true
        }
    }
    val firstLiveSection = visibleSections.first { it in LIVE_OPERATIONS }

    nav(SettingsHtml.Css.JUMP_RAIL) {
        attributes[SettingsHtml.Attr.ARIA_LABEL] = "Settings sections"
        span(SettingsHtml.Css.RAIL_GROUP_LABEL) { +"Configuration" }

        for (section in visibleSections) {
            if (section == firstLiveSection) {
                div(SettingsHtml.Css.RAIL_DIVIDER) {}
                span(SettingsHtml.Css.RAIL_GROUP_LABEL) { +"Live Operations" }
            }
            val isActive = section == activeSection
            val errorCount = validation?.errorCountForSection(section) ?: 0
            a(
                href = "#${section.id}",
                classes = if (isActive) SettingsHtml.Css.RAIL_LINK_ACTIVE else SettingsHtml.Css.RAIL_LINK,
            ) {
                attributes[SettingsHtml.Attr.DATA_RAIL_LINK] = section.id
                if (isActive) {
                    attributes[SettingsHtml.Attr.ARIA_CURRENT] = SettingsHtml.Attr.ARIA_CURRENT_TRUE
                }
                span { +section.label }
                when (section) {
                    SettingsSection.STATS,
                    SettingsSection.LOGS -> span(SettingsHtml.Css.RAIL_BADGE) { +"Live" }
                    SettingsSection.MAINTENANCE -> span(SettingsHtml.Css.RAIL_BADGE) { +SettingsHtml.Doc.BADGE_INSTANT }
                    else -> span(SettingsHtml.Css.RAIL_BADGE_ERROR) {
                        attributes[SettingsHtml.Attr.DATA_RAIL_ERROR] = section.id
                        if (errorCount == 0) attributes[SettingsHtml.Attr.HIDDEN] = ""
                        +errorCount.toString()
                    }
                }
            }
        }
    }
}
