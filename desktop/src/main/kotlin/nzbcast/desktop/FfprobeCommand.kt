package nzbcast.desktop

import nzbcast.server.playback.FFPROBE
import org.jetbrains.skiko.hostOs
import kotlin.io.path.Path
import kotlin.io.path.exists

/** Set by the Compose UI plugin, both in an installed app and when Gradle runs it. */
internal const val PROP_RESOURCES_DIR = "compose.application.resources.dir"

/** Where desktop/build.gradle.kts puts ffprobe and its license inside the app's resources. */
private const val FFMPEG_FOLDER = "ffmpeg"
private const val WINDOWS_FFPROBE = "$FFPROBE.exe"

/** The ffprobe that came with the app, or the one on `PATH` when [resourcesDir] has none. */
internal fun ffprobeCommand(
    resourcesDir: String?,
    isWindows: Boolean = hostOs.isWindows,
): String {
    if (resourcesDir == null) return FFPROBE

    val fileName = if (isWindows) WINDOWS_FFPROBE else FFPROBE
    val bundled = Path(resourcesDir, FFMPEG_FOLDER, fileName)

    return if (bundled.exists()) bundled.toString() else FFPROBE
}
