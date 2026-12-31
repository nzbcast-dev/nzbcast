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
import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import nzbcast.server.library.SeriesReleaseGroup
import nzbcast.server.library.SeriesTrackSelection
import nzbcast.server.settings.ROUTE_BACKUP
import nzbcast.server.settings.ROUTE_CLEAR_RELEASE_GROUPS
import nzbcast.server.settings.ROUTE_CLEAR_TRACK_SELECTIONS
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
        trackSelectionLocks(
            trackSelections = maintenance.trackSelections,
            rememberAudioSelections = maintenance.rememberAudioSelections,
            rememberSubtitleSelections = maintenance.rememberSubtitleSelections,
        )
        if (maintenance.canDownloadBackup) {
            libraryBackup()
        }
    }
}

private fun FlowContent.releaseGroupLocks(
    releaseGroups: List<SeriesReleaseGroup>,
    clampReleaseGroups: Boolean,
) = seriesLocks(
    title = "Release group locks",
    note = if (clampReleaseGroups) {
        "Series pinned to the release group of their last finished episode. Clear one or all to re-rank fresh."
    } else {
        "Not in use while 'Keep series on the same release group' is off."
    },
    emptyNote = "No series release groups locked.",
    clearAllLabel = "Clear all locks",
    rows = releaseGroups.map { [tmdbId, releaseGroup, seriesName] ->
        SeriesLockRow(
            tmdbId = tmdbId,
            seriesName = seriesName,
            summary = releaseGroup,
        )
    },
    rowClearLabel = "Clear release group lock for",
    clearAttribute = SettingsHtml.Attr.DATA_CLEAR_RELEASE_GROUPS,
    clearRoute = ROUTE_CLEAR_RELEASE_GROUPS,
    listId = SettingsHtml.Id.RELEASE_GROUP_LIST,
    emptyId = SettingsHtml.Id.RELEASE_GROUP_EMPTY,
    clearAllId = SettingsHtml.Id.CLEAR_ALL_RELEASE_GROUPS,
    statusId = SettingsHtml.Id.RELEASE_GROUP_STATUS,
)

private fun FlowContent.trackSelectionLocks(
    trackSelections: List<SeriesTrackSelection>,
    rememberAudioSelections: Boolean,
    rememberSubtitleSelections: Boolean,
) = seriesLocks(
    title = "Series track preferences",
    note = if (rememberAudioSelections || rememberSubtitleSelections) {
        "Series with remembered audio or subtitle choices. Clear one or all to return to your global defaults."
    } else {
        "Not in use while both track memory toggles are off."
    },
    emptyNote = "No series track preferences saved.",
    clearAllLabel = "Clear all track preferences",
    rows = trackSelections.map { selection ->
        SeriesLockRow(
            tmdbId = selection.tmdbId,
            seriesName = selection.seriesName,
            summary = selection.summary(),
        )
    },
    rowClearLabel = "Clear track preferences for",
    clearAttribute = SettingsHtml.Attr.DATA_CLEAR_TRACK_SELECTIONS,
    clearRoute = ROUTE_CLEAR_TRACK_SELECTIONS,
    listId = SettingsHtml.Id.TRACK_SELECTION_LIST,
    emptyId = SettingsHtml.Id.TRACK_SELECTION_EMPTY,
    clearAllId = SettingsHtml.Id.CLEAR_ALL_TRACK_SELECTIONS,
    statusId = SettingsHtml.Id.TRACK_SELECTION_STATUS,
)

private fun SeriesTrackSelection.summary(): String = listOfNotNull(
    audioLanguage?.let { "Audio $it" },
    subtitle?.summary(),
).joinToString(", ")

private fun SubtitleSelection.summary(): String = when (this) {
    SubtitleSelection.Off -> "Subtitles off"
    is SubtitleSelection.Track -> {
        val languageLabel = language ?: "untagged"
        val kindLabel = when (kind) {
            SubtitleTrackKind.DIALOGUE -> null
            SubtitleTrackKind.FORCED -> "forced"
            SubtitleTrackKind.HEARING_IMPAIRED -> "SDH"
            SubtitleTrackKind.DUBTITLE -> "dubtitle"
            SubtitleTrackKind.COMMENTARY -> "commentary"
        }

        if (kindLabel != null) "Subtitles $languageLabel ($kindLabel)" else "Subtitles $languageLabel"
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
