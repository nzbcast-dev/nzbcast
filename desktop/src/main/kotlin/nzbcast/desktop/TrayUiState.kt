package nzbcast.desktop

/** What the tray menu shows. [startsAtLogin] is null where the app cannot offer it, which leaves it out of the menu. */
data class TrayUiState(
    val server: ServerState,
    val startsAtLogin: Boolean?,
)
