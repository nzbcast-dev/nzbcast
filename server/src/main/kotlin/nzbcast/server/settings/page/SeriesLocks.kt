package nzbcast.server.settings.page

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.span
import nzbcast.server.settings.PARAM_TMDB_ID

private const val UNKNOWN_SERIES = "Unknown series"

/** A Maintenance list of what is saved per series, with a clear button on each row and one for all of them. */
internal fun FlowContent.seriesLocks(
    title: String,
    note: String,
    emptyNote: String,
    clearAllLabel: String,
    rows: List<SeriesLockRow>,
    rowClearLabel: String,
    clearAttribute: String,
    clearRoute: String,
    listId: String,
    emptyId: String,
    clearAllId: String,
    statusId: String,
) {
    div(SettingsHtml.Css.SUBSECTION) {
        h3 { +title }
        p(SettingsHtml.Css.MUTED) { +note }
        p(SettingsHtml.Css.MUTED) {
            id = emptyId
            if (rows.isNotEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
            +emptyNote
        }
        div(SettingsHtml.Css.LOCK_LIST) {
            id = listId
            if (rows.isEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
            for ([tmdbId, seriesName, summary] in rows) {
                val seriesLabel = seriesName ?: UNKNOWN_SERIES
                div(SettingsHtml.Css.LOCK_ROW) {
                    span(SettingsHtml.Css.LOCK_META) { +"$seriesLabel: $summary" }
                    button(
                        classes = SettingsHtml.Css.BUTTON_SECONDARY,
                        type = ButtonType.button,
                    ) {
                        attributes[clearAttribute] = "$clearRoute?$PARAM_TMDB_ID=$tmdbId"
                        attributes[SettingsHtml.Attr.ARIA_LABEL] = "$rowClearLabel $seriesLabel"
                        +"Clear"
                    }
                }
            }
        }
        div(SettingsHtml.Css.TEST_ACTION) {
            button(
                classes = SettingsHtml.Css.BUTTON_DANGER,
                type = ButtonType.button,
            ) {
                id = clearAllId
                attributes[clearAttribute] = clearRoute
                if (rows.isEmpty()) disabled = true
                +clearAllLabel
            }
            span(SettingsHtml.Css.TEST_RESULT) {
                id = statusId
                attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.STATUS
                attributes[SettingsHtml.Attr.ARIA_LIVE] = SettingsHtml.Attr.ARIA_LIVE_POLITE
            }
        }
    }
}
