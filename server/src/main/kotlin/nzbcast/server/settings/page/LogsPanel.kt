package nzbcast.server.settings.page

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.section
import nzbcast.server.logs.logsConsole
import nzbcast.server.logs.logsHeaderActions
import nzbcast.server.logs.logsStatusRow

internal fun FlowContent.logsPanel(logs: LogsPanelState) {
    section(SettingsHtml.Css.SETTINGS_CARD) {
        id = SettingsSection.LOGS.id
        div(SettingsHtml.Css.SECTION_HEAD) {
            div {
                h2 { +"Live Logs" }
                logsStatusRow()
            }
            div(SettingsHtml.Css.HEADER_LINKS) {
                logsHeaderActions(includeFullScreenLink = true)
            }
        }
        logsConsole(
            lines = logs.lines,
            maxLines = logs.maxLines,
            requestLoggingEnabled = logs.requestLoggingEnabled,
        )
    }
}
