package nzbcast.desktop.macos

import java.nio.file.Path
import kotlin.io.path.Path

/** Where macOS mounts a disk image, such as the installer itself. */
private const val MOUNTED_IMAGES_FOLDER = "/Volumes/"

/**
 * Part of the temporary path that macOS runs a downloaded app from until the user moves the app. The path changes at
 * each launch.
 */
private const val TRANSLOCATION_FOLDER = "/AppTranslocation/"

/** The app's own program when [appPath] will still be there at the next login; null for a copy not installed yet. */
internal fun installedExecutable(appPath: String?): Path? {
    if (appPath == null) return null
    if (appPath.startsWith(MOUNTED_IMAGES_FOLDER) || TRANSLOCATION_FOLDER in appPath) return null

    return Path(appPath)
}
