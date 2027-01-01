package nzbcast.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import nzbcast.desktop.resources.Res
import nzbcast.desktop.resources.tray_icon
import nzbcast.desktop.resources.tray_icon_color
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.skiko.hostOs

/** The whole interface of the desktop app: an icon in the menu bar or tray, and its menu. */
@Composable
fun ApplicationScope.TrayMenu(
    state: TrayUiState,
    controller: TrayController,
) {
    val isRunning = state.server == ServerState.Running
    // Only macOS recolors template icons; other systems need a colored icon that reads on dark and light taskbars.
    val icon = if (hostOs.isMacOS) Res.drawable.tray_icon else Res.drawable.tray_icon_color

    Tray(
        icon = painterResource(icon),
        tooltip = APP_NAME,
        menu = {
            Item(
                text = state.server.label(),
                enabled = false,
                onClick = {},
            )
            Separator()
            Item(
                text = "Open settings",
                enabled = isRunning,
                onClick = controller::onSettingsClicked,
            )
            Item(
                text = "Open logs",
                enabled = isRunning,
                onClick = controller::onLogsClicked,
            )
            state.startsAtLogin?.let { startsAtLogin ->
                CheckboxItem(
                    text = "Start at login",
                    checked = startsAtLogin,
                    onCheckedChange = controller::onStartAtLoginToggled,
                )
            }
            Separator()
            Item(
                text = "Quit $APP_NAME",
                onClick = controller::onQuitClicked,
            )
        },
    )
}

private fun ServerState.label(): String = when (this) {
    ServerState.Starting -> "$APP_NAME is starting"
    ServerState.Running -> "$APP_NAME is running"
    is ServerState.Failed -> "$APP_NAME is not running: $reason"
}
