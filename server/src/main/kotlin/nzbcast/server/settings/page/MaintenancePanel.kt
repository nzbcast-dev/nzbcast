package nzbcast.server.settings.page

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.span
import nzbcast.server.library.SeriesReleaseGroup
import nzbcast.server.settings.PARAM_TMDB_ID
import nzbcast.server.settings.ROUTE_BACKUP
import nzbcast.server.settings.ROUTE_CLEAR_RELEASE_GROUPS
import nzbcast.server.settings.ROUTE_RESET_FAILED

internal fun FlowContent.maintenancePanel(maintenance: MaintenanceState) {
    val expiryPeriod = formatCount(
        count = maintenance.failureTtlDays.toLong(),
        singular = "day",
    )
    val failedText = formatCount(
        count = maintenance.failedReleaseCount,
        singular = "failed release",
    )
    val unavailableText = formatCount(
        count = maintenance.unavailableTitleCount,
        singular = "unavailable title",
    )
    val hiddenText = formatCount(
        count = maintenance.hiddenPlayabilityCount,
        singular = "hidden title",
    )

    settingsCard(
        section = SettingsSection.MAINTENANCE,
        title = "Live Maintenance",
        description = "Instant server actions that run immediately without saving or restarting.",
        badge = SettingsHtml.Doc.BADGE_INSTANT,
    ) {
        div(SettingsHtml.Css.SUBSECTION) {
            h3 { +"Failed & hidden titles" }
            p(SettingsHtml.Css.MUTED) {
                +"Dead releases and unavailable titles expire automatically after $expiryPeriod or when settings "
                +"are saved. Clear them now to retry newer posts and show hidden trending titles again."
            }
            div(SettingsHtml.Css.MAINTENANCE_ROW) {
                span(SettingsHtml.Css.MUTED) {
                    id = SettingsHtml.Id.FAILED_COUNTS
                    +"$failedText, $unavailableText, $hiddenText"
                }
                div(SettingsHtml.Css.TEST_ROW) {
                    button(
                        classes = SettingsHtml.Css.BUTTON_SECONDARY,
                        type = ButtonType.button,
                    ) {
                        id = SettingsHtml.Id.RESET_FAILED
                        attributes[SettingsHtml.Attr.DATA_RESET_FAILED] = ROUTE_RESET_FAILED
                        +"Clear failed, unavailable & hidden"
                    }
                    span(SettingsHtml.Css.TEST_RESULT) {
                        id = SettingsHtml.Id.RESET_FAILED_STATUS
                        attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.STATUS
                        attributes[SettingsHtml.Attr.ARIA_LIVE] = SettingsHtml.Attr.ARIA_LIVE_POLITE
                    }
                }
            }
        }

        releaseGroupLocks(
            releaseGroups = maintenance.releaseGroups,
            clampReleaseGroups = maintenance.clampReleaseGroups,
        )
        if (maintenance.canDownloadBackup) {
            libraryBackup()
        }
    }
}

private fun FlowContent.releaseGroupLocks(
    releaseGroups: List<SeriesReleaseGroup>,
    clampReleaseGroups: Boolean,
) {
    div(SettingsHtml.Css.SUBSECTION) {
        h3 { +"Release group locks" }
        p(SettingsHtml.Css.MUTED) {
            if (clampReleaseGroups) {
                +"Series pinned to the release group of their last finished episode. Clear one or all to "
                +"re-rank fresh."
            } else {
                +"Not in use while 'Keep series on the same release group' is off."
            }
        }
        p(SettingsHtml.Css.MUTED) {
            id = SettingsHtml.Id.RELEASE_GROUP_EMPTY
            if (releaseGroups.isNotEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
            +"No series release groups locked."
        }
        div(SettingsHtml.Css.LOCK_LIST) {
            id = SettingsHtml.Id.RELEASE_GROUP_LIST
            if (releaseGroups.isEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
            for (group in releaseGroups) {
                val seriesLabel = group.seriesName ?: "Unknown series"
                div(SettingsHtml.Css.LOCK_ROW) {
                    span(SettingsHtml.Css.LOCK_META) {
                        +"$seriesLabel: ${group.releaseGroup}"
                    }
                    button(
                        classes = SettingsHtml.Css.BUTTON_SECONDARY,
                        type = ButtonType.button,
                    ) {
                        attributes[SettingsHtml.Attr.DATA_CLEAR_RELEASE_GROUPS] =
                            "$ROUTE_CLEAR_RELEASE_GROUPS?$PARAM_TMDB_ID=${group.tmdbId}"
                        attributes[SettingsHtml.Attr.ARIA_LABEL] = "Clear release group lock for $seriesLabel"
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
                id = SettingsHtml.Id.CLEAR_ALL_RELEASE_GROUPS
                attributes[SettingsHtml.Attr.DATA_CLEAR_RELEASE_GROUPS] = ROUTE_CLEAR_RELEASE_GROUPS
                if (releaseGroups.isEmpty()) disabled = true
                +"Clear all locks"
            }
            span(SettingsHtml.Css.TEST_RESULT) {
                id = SettingsHtml.Id.RELEASE_GROUP_STATUS
                attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.STATUS
                attributes[SettingsHtml.Attr.ARIA_LIVE] = SettingsHtml.Attr.ARIA_LIVE_POLITE
            }
        }
    }
}

private fun FlowContent.libraryBackup() {
    div(SettingsHtml.Css.SUBSECTION) {
        h3 { +"Library backup" }
        div(SettingsHtml.Css.MAINTENANCE_ROW) {
            p(SettingsHtml.Css.MUTED) {
                +"Download a consistent snapshot of library.db (My List, watch progress, preferences, and locks)."
            }
            a(
                href = ROUTE_BACKUP,
                classes = "${SettingsHtml.Css.BUTTON_SECONDARY} ${SettingsHtml.Css.BUTTON_LINK}",
            ) {
                id = SettingsHtml.Id.BACKUP_LIBRARY
                +"Download library backup"
            }
        }
    }
}
