package nzbcast.server.settings.page

/** A top-level section on the settings page. */
internal enum class SettingsSection(
    val id: String,
    val label: String,
) {
    CATALOG(
        id = "catalog",
        label = "Catalog",
    ),
    PLAYBACK(
        id = "playback",
        label = "Playback",
    ),
    INDEXERS(
        id = "indexers",
        label = "Indexers",
    ),
    USENET(
        id = "usenet",
        label = "Usenet Servers",
    ),
    ACCESS(
        id = "access",
        label = "Access & Network",
    ),
    STATS(
        id = "stats",
        label = "Stats",
    ),
    MAINTENANCE(
        id = "maintenance",
        label = "Maintenance",
    ),
    LOGS(
        id = "logs",
        label = "Logs",
    ),
}
