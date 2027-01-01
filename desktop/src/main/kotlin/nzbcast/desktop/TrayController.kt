package nzbcast.desktop

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import nzbcast.server.SERVER_PORT
import nzbcast.server.settings.ROUTE_LOGS
import nzbcast.server.settings.ROUTE_SETTINGS
import java.io.IOException

private val logger = KotlinLogging.logger {}
private const val SERVER_URL = "http://localhost:$SERVER_PORT"

/** Holds the tray menu's state and acts on its clicks. [loginItem] is null when the app cannot start at login. */
class TrayController(
    server: ServerRunner,
    private val loginItem: LoginItem?,
    scope: CoroutineScope,
    private val openInBrowser: (url: String) -> Unit,
    private val quit: () -> Unit,
) {
    private val mutableStartsAtLogin = MutableStateFlow(readStartsAtLogin())

    val state: StateFlow<TrayUiState> = combine(
        flow = server.state,
        flow2 = mutableStartsAtLogin,
        transform = ::TrayUiState,
    ).stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = TrayUiState(
            server = server.state.value,
            startsAtLogin = mutableStartsAtLogin.value,
        ),
    )

    fun onSettingsClicked() = openInBrowser("$SERVER_URL$ROUTE_SETTINGS")

    fun onLogsClicked() = openInBrowser("$SERVER_URL$ROUTE_LOGS")

    fun onStartAtLoginToggled(enabled: Boolean) {
        try {
            loginItem?.setEnabled(enabled)
        } catch (exception: IOException) {
            logger.error(exception) { "Could not change whether $APP_NAME starts at login" }
        }

        mutableStartsAtLogin.value = readStartsAtLogin()
    }

    fun onQuitClicked() = quit()

    private fun readStartsAtLogin(): Boolean? = try {
        loginItem?.isEnabled()
    } catch (exception: IOException) {
        logger.error(exception) { "Could not read whether $APP_NAME starts at login" }
        false
    }
}
