package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.passwordInput
import kotlinx.html.span
import nzbcast.api.FrontendSettings
import nzbcast.server.settings.KEY_NZBCAST_HOSTNAMES
import nzbcast.server.settings.KEY_NZBCAST_LOG_REQUESTS
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD_CONFIRM
import nzbcast.server.settings.KEY_NZBCAST_SERVER_NAME
import nzbcast.server.settings.UserAgentSetting
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.hasValue
import nzbcast.server.settings.parseBooleanFlag

internal fun FlowContent.accessPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    validation: SettingsValidationResult?,
    hasPassword: Boolean,
    configDir: String,
    dataDir: String,
) {
    val passwordSet = hasPassword || !savedValues[KEY_NZBCAST_PASSWORD].isNullOrBlank()
    val logRequests = submittedForm?.booleanOrNull(KEY_NZBCAST_LOG_REQUESTS)
        ?: savedValues[KEY_NZBCAST_LOG_REQUESTS]?.parseBooleanFlag()
        ?: false
    val hasUserAgentErrors = validation != null && UserAgentSetting.entries.any { setting ->
        validation.errorsForField(setting.key).isNotEmpty()
    }

    settingsCard(
        section = SettingsSection.ACCESS,
        title = "Access & Network",
        description = "Asked for by this page, the logs, and apps signing in with any user name.",
    ) {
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
                reenterRequired = submittedForm.hasValue(KEY_NZBCAST_PASSWORD),
                hint = "Blank keeps the current one. Forgot it? Delete NZBCAST_PASSWORD from server.env " +
                    "and restart.",
                columns = 3,
                autocomplete = SettingsHtml.Attr.AUTOCOMPLETE_NEW_PASSWORD,
                errors = validation?.errorsForField(KEY_NZBCAST_PASSWORD).orEmpty(),
            )
            val confirmErrors = validation?.errorsForField(KEY_NZBCAST_PASSWORD_CONFIRM).orEmpty()
            div(
                fieldGroupClasses(
                    columns = 3,
                    errors = confirmErrors,
                ),
            ) {
                label {
                    htmlFor = KEY_NZBCAST_PASSWORD_CONFIRM
                    span(SettingsHtml.Css.LABEL) { +"Confirm new password" }
                }
                passwordInput(name = KEY_NZBCAST_PASSWORD_CONFIRM) {
                    id = KEY_NZBCAST_PASSWORD_CONFIRM
                    attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_NEW_PASSWORD
                    placeholder = "Repeat new password"
                    if (confirmErrors.isNotEmpty()) {
                        attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                        attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] =
                            SettingsHtml.Id.errorFor(KEY_NZBCAST_PASSWORD_CONFIRM)
                    }
                }
                fieldErrorSpan(
                    fieldName = KEY_NZBCAST_PASSWORD_CONFIRM,
                    errors = confirmErrors,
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
        subGroup(
            title = "Outbound HTTP (${UserAgentSetting.entries.size})",
            description = "User-Agent headers sent to external services. Leave blank to use the default shown.",
            open = hasUserAgentErrors,
        ) {
            div(SettingsHtml.Css.FIELDS) {
                for (setting in UserAgentSetting.entries) {
                    textField(
                        name = setting.key,
                        label = setting.label,
                        value = scalar(setting.key),
                        placeholder = setting.default,
                        hint = setting.hint,
                        columns = 3,
                        errors = validation?.errorsForField(setting.key).orEmpty(),
                    )
                }
            }
        }
        if (configDir.isNotBlank() || dataDir.isNotBlank()) {
            div(SettingsHtml.Css.INFO_BOX) {
                if (configDir.isNotBlank()) {
                    span { +"Config directory: $configDir" }
                }
                if (dataDir.isNotBlank()) {
                    span { +"Data directory: $dataDir" }
                }
            }
        }
    }
}
