package nzbcast.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import nzbcast.desktop.resources.Res
import nzbcast.desktop.resources.tray_icon
import org.jetbrains.compose.resources.painterResource

/** The whole interface of the desktop app: an icon in the menu bar or tray, and its menu. */
@Composable
fun ApplicationScope.TrayMenu(
    state: TrayUiState,
    controller: TrayController,
) {
    val isRunning = state.server == ServerState.Running

    Tray(
        icon = painterResource(Res.drawable.tray_icon),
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
