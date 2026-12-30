package nzbcast.server.settings.page

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.span
import kotlinx.html.unsafe

internal fun FlowContent.qrCodeCard(settingsUrl: String) {
    div(SettingsHtml.Css.QR_CARD) {
        div(SettingsHtml.Css.TELEMETRY_LABEL) {
            span { +"Open on phone" }
        }
        div(SettingsHtml.Css.QR_FRAME) {
            attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.IMG
            attributes[SettingsHtml.Attr.ARIA_LABEL] = "QR code for $settingsUrl"
            unsafe {
                raw(qrCodeSvg(content = settingsUrl))
            }
        }
        div(SettingsHtml.Css.QR_URL) {
            +settingsUrl
        }
    }
}
