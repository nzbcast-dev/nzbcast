package nzbcast.desktop.macos

import nzbcast.desktop.LoginItem
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

private const val AGENT_LABEL = "nzbcast.desktop"
private const val PROP_USER_HOME = "user.home"

/**
 * Starts the app at login, through a macOS launch agent: a file that names [executable] and that macOS reads at every
 * login.
 */
class LaunchAgent(
    executable: Path,
    private val agentFile: Path = Path(
        System.getProperty(PROP_USER_HOME),
        "Library",
        "LaunchAgents",
        "$AGENT_LABEL.plist",
    ),
) : LoginItem {
    private val executableElement = "<string>${executable.toString().escapeXml()}</string>"

    private val agentContents = """
        <?xml version="1.0" encoding="UTF-8"?>
        <plist version="1.0">
        <dict>
            <key>Label</key>
            <string>$AGENT_LABEL</string>
            <key>ProgramArguments</key>
            <array>
                $executableElement
            </array>
            <key>ProcessType</key>
            <string>Interactive</string>
            <key>RunAtLoad</key>
            <true/>
        </dict>
        </plist>
    """.trimIndent()

    /** False for a file that names another path, so an app that has moved shows as off and can be turned on again. */
    override fun isEnabled(): Boolean = agentFile.exists() && executableElement in agentFile.readText()

    override fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            agentFile.deleteIfExists()
            return
        }

        agentFile.createParentDirectories()
        agentFile.writeText(agentContents)
    }
}

private fun String.escapeXml(): String =
    replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
