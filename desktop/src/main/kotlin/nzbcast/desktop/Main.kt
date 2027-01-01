package nzbcast.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.application
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nzbcast.app.runJellyfinServer
import nzbcast.desktop.macos.LaunchAgent
import nzbcast.desktop.windows.RegistryRunKey
import org.jetbrains.skiko.hostOs
import java.awt.Desktop
import java.io.IOException
import java.net.URI
import kotlin.system.exitProcess
import nzbcast.desktop.macos.installedExecutable as installedMacExecutable
import nzbcast.desktop.windows.installedExecutable as installedWindowsExecutable

private val logger = KotlinLogging.logger {}

/** Set by the launcher of an installed app, and missing when Gradle runs it. */
private const val PROP_APP_PATH = "jpackage.app-path"

/** The desktop app: the server, with a tray menu in place of a terminal. */
fun main() {
    val server = ServerRunner { onStarted ->
        runJellyfinServer(
            ffprobeCommand = ffprobeCommand(resourcesDir = System.getProperty(PROP_RESOURCES_DIR)),
            onStarted = onStarted,
        )
    }
    val controller = TrayController(
        server = server,
        loginItem = loginItem(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        openInBrowser = ::openInBrowser,
        // The server's shutdown hook stops it cleanly.
        quit = { exitProcess(0) },
    )

    server.start()

    application {
        // Not collectAsStateWithLifecycle: a menu bar app has no window, so no lifecycle to follow.
        val state by controller.state.collectAsState()

        TrayMenu(
            state = state,
            controller = controller,
        )
    }
}

/** The [LoginItem] for the running system, or null when this system or this copy of the app has none. */
private fun loginItem(): LoginItem? {
    val appPath = System.getProperty(PROP_APP_PATH)

    return when {
        hostOs.isMacOS -> installedMacExecutable(appPath = appPath)?.let { LaunchAgent(executable = it) }
        hostOs.isWindows -> installedWindowsExecutable(appPath = appPath)?.let { RegistryRunKey(executable = it) }
        else -> null
    }
}

private fun openInBrowser(url: String) {
    try {
        Desktop.getDesktop().browse(URI(url))
    } catch (exception: IOException) {
        logger.error(exception) { "Could not open $url" }
    } catch (exception: UnsupportedOperationException) {
        logger.error(exception) { "Could not open $url" }
    }
}
