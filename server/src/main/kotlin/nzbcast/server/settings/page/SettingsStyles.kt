package nzbcast.server.settings.page

private const val SETTINGS_STYLE_RESOURCE = "settings/settings.css"

/** Shared Canopy palette and layout styles for sign-in, first-run password setup, and sectioned settings. */
internal val SETTINGS_STYLE: String by lazy {
    loadSettingsResource(SETTINGS_STYLE_RESOURCE)
}

internal fun loadSettingsResource(path: String): String {
    val stream = SettingsHtml::class.java.classLoader.getResourceAsStream(path)
        ?: error("Missing settings resource: $path")
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
}
