package nzbcast.server.settings.page

import nzbcast.server.ui.UI_TOKENS_STYLE
import nzbcast.server.ui.loadTextResource

private const val SETTINGS_STYLE_RESOURCE = "settings/settings.css"

/** Shared Midnight Obsidian & Broadcast Teal styles for sign-in, first-run password setup, and sectioned settings. */
internal val SETTINGS_STYLE: String by lazy {
    "$UI_TOKENS_STYLE\n${loadTextResource(SETTINGS_STYLE_RESOURCE)}"
}
