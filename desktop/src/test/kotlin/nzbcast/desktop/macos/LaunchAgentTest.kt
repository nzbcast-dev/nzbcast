package nzbcast.desktop.macos

import org.jetbrains.skiko.hostOs
import org.w3c.dom.Element
import java.io.IOException
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchAgentTest {
    private val agentFile = createTempDirectory().resolve("LaunchAgents/nzbcast.desktop.plist")

    @Test
    fun `turning it on and off writes and removes the launch agent`() {
        val agent = launchAgent()
        assertFalse(agent.isEnabled())

        agent.setEnabled(true)
        assertTrue(agent.isEnabled())

        agent.setEnabled(false)
        assertFalse(agent.isEnabled())
        assertFalse(agentFile.exists())
    }

    @Test
    fun `turning it off twice is fine`() {
        val agent = launchAgent()

        agent.setEnabled(false)
        agent.setEnabled(false)

        assertFalse(agent.isEnabled())
    }

    @Test
    fun `an app that has moved shows as off until it is turned on again`() {
        val original = launchAgent(executable = Path("/Volumes/NzbCast/NzbCast.app/Contents/MacOS/NzbCast"))
        original.setEnabled(true)

        val moved = launchAgent()
        assertFalse(moved.isEnabled())

        moved.setEnabled(true)

        assertTrue(moved.isEnabled())
    }

    @Test
    fun `a file written by another version still counts as on`() {
        val agent = launchAgent()
        agent.setEnabled(true)
        agentFile.writeText(agentFile.readText().replace("Interactive", "Standard"))

        assertTrue(agent.isEnabled())
    }

    @Test
    fun `a path with XML characters survives`() {
        if (hostOs.isWindows) return

        val executable = Path("/Applications/Film & <TV>/NzbCast")

        launchAgent(executable).setEnabled(true)

        assertEquals(
            expected = executable.toString(),
            actual = programArgument(),
        )
    }

    @Test
    fun `turning it on reports a file that cannot be written`() {
        val fileInPlaceOfFolder = createTempFile()
        val agent = launchAgent(agentFile = fileInPlaceOfFolder.resolve("nzbcast.desktop.plist"))

        assertFailsWith<IOException> { agent.setEnabled(true) }
        assertFalse(agent.isEnabled())
    }

    private fun launchAgent(
        executable: Path = Path("/Applications/NzbCast.app/Contents/MacOS/NzbCast"),
        agentFile: Path = this.agentFile,
    ) = LaunchAgent(
        executable = executable,
        agentFile = agentFile,
    )

    private fun programArgument(): String {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(agentFile.toFile())
        val arguments = document.getElementsByTagName("array").item(0) as Element

        return arguments.getElementsByTagName("string").item(0).textContent
    }
}
