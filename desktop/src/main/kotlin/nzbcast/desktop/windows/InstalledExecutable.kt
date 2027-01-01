package nzbcast.desktop.windows

import java.nio.file.Path
import kotlin.io.path.Path

/** The app's own program when [appPath] is present; null when Gradle runs the app directly. */
internal fun installedExecutable(appPath: String?): Path? {
    if (appPath.isNullOrBlank()) return null

    return Path(appPath)
}
