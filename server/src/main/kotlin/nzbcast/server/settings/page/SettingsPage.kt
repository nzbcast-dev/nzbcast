package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.aside
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.footer
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.style
import kotlinx.html.submitInput
import kotlinx.html.title
import kotlinx.html.unsafe
import nzbcast.server.logs.LOGS_SCRIPT
import nzbcast.server.playback.BlockUsageSnapshot
import nzbcast.server.settings.ROUTE_SETTINGS
import nzbcast.server.settings.form.BlockFormRow
import nzbcast.server.settings.form.IndexerFormRow
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.isChecked
import nzbcast.server.sources.IndexerStatus
import nzbcast.server.stats.ServerStatsSnapshot

internal fun HTML.settingsPage(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    indexers: List<IndexerFormRow>,
    blocks: List<BlockFormRow>,
    validation: SettingsValidationResult?,
    savedBanner: Boolean,
    bootId: String? = null,
    indexerStatuses: Map<Int, IndexerStatus>,
    blockUsage: Map<Int, BlockUsageSnapshot>,
    missing: List<String>,
    hasPassword: Boolean,
    configDir: String,
    dataDir: String,
    maintenance: MaintenanceState,
    stats: ServerStatsSnapshot? = null,
    logs: LogsPanelState?,
    phoneSettingsUrl: String?,
) {
    fun scalar(key: String): String =
        submittedForm?.get(key) ?: savedValues[key].orEmpty()

    fun isChecked(key: String): Boolean =
        submittedForm?.isChecked(key) == true

    val activeSection = validation?.firstErrorSection ?: SettingsSection.CATALOG

    lang = SettingsHtml.Doc.LANG_EN
    head {
        meta(charset = SettingsHtml.Doc.CHARSET_UTF8)
        meta(
            name = SettingsHtml.Doc.META_VIEWPORT,
            content = SettingsHtml.Doc.VIEWPORT_CONTENT,
        )
        title("NzbCast settings")
        if (stats != null) {
            style { unsafe { raw(UPLOT_STYLE) } }
        }
        style { unsafe { raw(SETTINGS_STYLE) } }
    }
    body {
        div(SettingsHtml.Css.PAGE_SHELL) {
            header(SettingsHtml.Css.PAGE_HEADER) {
                div(SettingsHtml.Css.HEADER_TOP) {
                    div {
                        h1 { +"NzbCast settings" }
                        p(SettingsHtml.Css.MUTED) {
                            +"Saving restarts the server. Apps reconnect by themselves a few seconds later."
                        }
                    }
                    div(SettingsHtml.Css.HEADER_LINKS) {
                        healthCheckButton("Health")
                    }
                }
            }
            if (savedBanner) {
                p(SettingsHtml.Css.SAVED) {
                    attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.STATUS
                    bootId?.takeIf(String::isNotBlank)?.let { attributes[SettingsHtml.Attr.DATA_BOOT_ID] = it }
                    +"Saved. The server is restarting and will be back in a few seconds."
                }
            }
            if (validation != null && !validation.isValid) {
                div(SettingsHtml.Css.ERROR_BANNER) {
                    id = SettingsHtml.Id.SERVER_ERROR_BANNER
                    attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.ALERT
                    +"Please fix the highlighted settings before saving."
                }
            }
            div(SettingsHtml.Css.SETTINGS_LAYOUT) {
                aside(SettingsHtml.Css.SETTINGS_SIDEBAR) {
                    jumpRail(
                        activeSection = activeSection,
                        validation = validation,
                        showStats = stats != null,
                        showLogs = logs != null,
                    )
                    telemetryStrip(
                        missing = missing,
                        savedBanner = savedBanner,
                        indexers = indexers,
                        indexerStatuses = indexerStatuses,
                        blocks = blocks,
                        blockUsage = blockUsage,
                        maintenance = maintenance,
                    )
                    if (phoneSettingsUrl != null) {
                        qrCodeCard(settingsUrl = phoneSettingsUrl)
                    }
                }
                main(SettingsHtml.Css.SETTINGS_CONTENT) {
                    form(
                        action = ROUTE_SETTINGS,
                        method = FormMethod.post,
                    ) {
                        id = SettingsHtml.Id.SETTINGS_FORM
                        attributes[SettingsHtml.Attr.NOVALIDATE] = ""
                        attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_OFF
                        div(SettingsHtml.Css.SECTIONS) {
                            catalogPanel(
                                savedValues = savedValues,
                                submittedForm = submittedForm,
                                scalar = ::scalar,
                                isChecked = ::isChecked,
                                validation = validation,
                            )
                            playbackPanel(
                                savedValues = savedValues,
                                submittedForm = submittedForm,
                                scalar = ::scalar,
                                validation = validation,
                            )
                            indexersPanel(
                                savedValues = savedValues,
                                indexers = indexers,
                                validation = validation,
                                indexerStatuses = indexerStatuses,
                            )
                            usenetPanel(
                                savedValues = savedValues,
                                submittedForm = submittedForm,
                                scalar = ::scalar,
                                isChecked = ::isChecked,
                                blocks = blocks,
                                blockUsage = blockUsage,
                                validation = validation,
                            )
                            accessPanel(
                                savedValues = savedValues,
                                submittedForm = submittedForm,
                                scalar = ::scalar,
                                validation = validation,
                                hasPassword = hasPassword,
                                configDir = configDir,
                                dataDir = dataDir,
                            )
                        }
                    }
                    if (stats != null) {
                        statsPanel(snapshot = stats)
                    }
                    maintenancePanel(maintenance = maintenance)
                    if (logs != null) {
                        logsPanel(logs = logs)
                    }
                    val initiallyDirty = (validation != null && !validation.isValid) ||
                        (!savedBanner && missing.isNotEmpty())
                    footer(SettingsHtml.Css.STICKY_SAVE) {
                        id = SettingsHtml.Id.STICKY_SAVE
                        if (initiallyDirty) {
                            attributes[SettingsHtml.Attr.DATA_INITIALLY_DIRTY] = FLAG_TRUE
                        }
                        span(SettingsHtml.Css.SAVE_NOTE) {
                            +"Unsaved changes."
                        }
                        submitInput {
                            attributes[SettingsHtml.Attr.FORM] = SettingsHtml.Id.SETTINGS_FORM
                            value = "Save and restart"
                        }
                    }
                }
            }
        }
        script(type = SettingsHtml.Doc.MIME_JSON) {
            id = SettingsHtml.Id.SETTINGS_CONFIG
            unsafe { raw(SETTINGS_CLIENT_CONFIG_JSON) }
        }
        script { unsafe { raw(SETTINGS_SCRIPT) } }
        if (stats != null) {
            script { unsafe { raw(UPLOT_SCRIPT) } }
            script { unsafe { raw(STATS_SCRIPT) } }
        }
        if (logs != null) {
            script { unsafe { raw(LOGS_SCRIPT) } }
        }
    }
}
