package nzbcast.server.settings.page

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.nav
import kotlinx.html.span
import nzbcast.server.settings.form.SettingsValidationResult

internal fun FlowContent.jumpRail(
    activeSection: SettingsSection,
    validation: SettingsValidationResult?,
    showLogs: Boolean,
) {
    nav(SettingsHtml.Css.JUMP_RAIL) {
        attributes[SettingsHtml.Attr.ARIA_LABEL] = "Settings sections"
        span(SettingsHtml.Css.RAIL_GROUP_LABEL) { +"Configuration" }
        for (section in SettingsSection.entries) {
            if (section == SettingsSection.LOGS && !showLogs) continue
            if (section == SettingsSection.MAINTENANCE) {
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
                    SettingsSection.MAINTENANCE -> span(SettingsHtml.Css.RAIL_BADGE) { +SettingsHtml.Doc.BADGE_INSTANT }
                    SettingsSection.LOGS -> span(SettingsHtml.Css.RAIL_BADGE) { +"Live" }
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
