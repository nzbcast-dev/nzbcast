package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.section
import kotlinx.html.span
import nzbcast.api.FrontendSettings
import nzbcast.server.library.SeriesReleaseGroup
import nzbcast.server.settings.KEY_NZBCAST_HOSTNAMES
import nzbcast.server.settings.KEY_NZBCAST_LOG_REQUESTS
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD_CONFIRM
import nzbcast.server.settings.KEY_NZBCAST_SERVER_NAME
import nzbcast.server.settings.PARAM_TMDB_ID
import nzbcast.server.settings.ROUTE_BACKUP
import nzbcast.server.settings.ROUTE_CLEAR_RELEASE_GROUPS
import nzbcast.server.settings.ROUTE_RESET_FAILED
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.parseBooleanFlag

internal fun FlowContent.accessPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    validation: SettingsValidationResult?,
    missing: List<String>,
    hasPassword: Boolean,
    configDir: String,
    dataDir: String,
    maintenance: MaintenanceState,
    active: Boolean,
) {
    val passwordSet = hasPassword || !savedValues[KEY_NZBCAST_PASSWORD].isNullOrBlank()
    val logRequests = submittedForm?.booleanOrNull(KEY_NZBCAST_LOG_REQUESTS)
        ?: savedValues[KEY_NZBCAST_LOG_REQUESTS]?.parseBooleanFlag()
        ?: false
    val healthSummary = if (missing.isEmpty()) {
        "Configured (ready)"
    } else {
        "Unconfigured (missing: ${missing.joinToString(", ")})"
    }

    div(SettingsHtml.Css.TAB_PANEL) {
        id = SettingsHtml.Id.panel(SettingsSection.ACCESS)
        attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.TABPANEL
        attributes[SettingsHtml.Attr.DATA_TAB_PANEL] = SettingsSection.ACCESS.id
        if (!active) attributes[SettingsHtml.Attr.HIDDEN] = ""

        section {
            h2 { +"Access & Network" }
            p(SettingsHtml.Css.MUTED) { +"Asked for by this page, the logs, and apps signing in with any user name." }
            div(SettingsHtml.Css.FIELDS) {
                textField(
                    name = KEY_NZBCAST_SERVER_NAME,
                    label = "Server name",
                    value = scalar(KEY_NZBCAST_SERVER_NAME),
                    placeholder = FrontendSettings.DEFAULT_SERVER_NAME,
                    hint = "Shown in Jellyfin apps when choosing or connecting to this server.",
                    columns = 6,
                    errors = validation?.errorsForField(KEY_NZBCAST_SERVER_NAME).orEmpty(),
                )
                secretField(
                    name = KEY_NZBCAST_PASSWORD,
                    label = "New password",
                    hasSaved = passwordSet,
                    required = false,
                    hint = "Blank keeps the current one. Forgot it? Delete NZBCAST_PASSWORD from server.env " +
                        "and restart.",
                    columns = 3,
                    autocomplete = SettingsHtml.Attr.AUTOCOMPLETE_NEW_PASSWORD,
                    errors = validation?.errorsForField(KEY_NZBCAST_PASSWORD).orEmpty(),
                )
                div("${SettingsHtml.Css.FIELD_GROUP} ${SettingsHtml.Css.span(3)}") {
                    label {
                        htmlFor = KEY_NZBCAST_PASSWORD_CONFIRM
                        span(SettingsHtml.Css.LABEL) { +"Confirm new password" }
                    }
                    passwordInput(name = KEY_NZBCAST_PASSWORD_CONFIRM) {
                        id = KEY_NZBCAST_PASSWORD_CONFIRM
                        attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_NEW_PASSWORD
                        placeholder = "Repeat new password"
                    }
                    fieldErrorSpan(
                        fieldName = KEY_NZBCAST_PASSWORD_CONFIRM,
                        errors = validation?.errorsForField(KEY_NZBCAST_PASSWORD_CONFIRM).orEmpty(),
                    )
                }
                textField(
                    name = KEY_NZBCAST_HOSTNAMES,
                    label = "Additional hostnames",
                    value = scalar(KEY_NZBCAST_HOSTNAMES),
                    placeholder = "box.tail1234.ts.net, media.example.com",
                    hint = "Optional comma- or space-separated hostnames or IPs accepted besides localhost " +
                        "and LAN names.",
                    columns = 6,
                    errors = validation?.errorsForField(KEY_NZBCAST_HOSTNAMES).orEmpty(),
                )
                checkboxField(
                    name = KEY_NZBCAST_LOG_REQUESTS,
                    label = "Log every HTTP request",
                    checked = logRequests,
                    hint = "Records each completed request to /logs with auth tokens redacted. Useful for debugging.",
                )
            }
            div(SettingsHtml.Css.INFO_BOX) {
                span { +"Server status: $healthSummary" }
                if (configDir.isNotBlank()) {
                    span { +"Config directory: $configDir" }
                }
                if (dataDir.isNotBlank()) {
                    span { +"Data directory: $dataDir" }
                }
            }
        }

        maintenanceSection(maintenance)
    }
}

private fun FlowContent.maintenanceSection(maintenance: MaintenanceState) {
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

    section {
        h2 { +"Maintenance" }
        p(SettingsHtml.Css.MUTED) {
            +"Dead releases and unavailable titles expire automatically after $expiryPeriod or when settings "
            +"are saved. Clear them now to retry newer posts and show hidden trending titles again."
        }
        div(SettingsHtml.Css.INFO_BOX) {
            span {
                id = SettingsHtml.Id.FAILED_COUNTS
                +"$failedText, $unavailableText, $hiddenText"
            }
        }
        div(SettingsHtml.Css.TEST_ACTION) {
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
    div(SettingsHtml.Css.MAINTENANCE_SUBSECTION) {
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
                classes = SettingsHtml.Css.BUTTON_SECONDARY,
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
    div(SettingsHtml.Css.MAINTENANCE_SUBSECTION) {
        h3 { +"Library backup" }
        p(SettingsHtml.Css.MUTED) {
            +"Download a consistent snapshot of library.db (My List, watch progress, preferences, and locks)."
        }
        div(SettingsHtml.Css.TEST_ACTION) {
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

private fun formatCount(
    count: Long,
    singular: String,
): String = if (count == 1L) "1 $singular" else "$count ${singular}s"
