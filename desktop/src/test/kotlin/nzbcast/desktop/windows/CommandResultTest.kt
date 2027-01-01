package nzbcast.desktop.windows

import org.jetbrains.skiko.hostOs
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

class CommandResultTest {
    @Test
    fun `runProcess fails when a command exceeds the timeout`() {
        val slowCommand = if (hostOs.isWindows) {
            listOf("powershell", "-NoProfile", "-Command", "Start-Sleep 5")
        } else {
            listOf("sleep", "5")
        }

        assertFailsWith<IOException> {
            runProcess(
                command = slowCommand,
                timeout = 50.milliseconds,
            )
        }
    }
}
