package nzbcast.desktop.windows

import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val DEFAULT_EXECUTABLE = """C:\Users\Alice\AppData\Local\Programs\NzbCast\NzbCast.exe"""
private const val REG_COMMAND = """C:\Windows\System32\reg.exe"""
private const val RUN_KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""

class RegistryRunKeyTest {
    @Test
    fun `turning it on and off sends the exact reg commands and updates enabled state`() {
        val registry = FakeRegistry()
        val runKey = registryRunKey(registry = registry)
        assertFalse(runKey.isEnabled())

        runKey.setEnabled(true)
        assertTrue(runKey.isEnabled())
        assertEquals(
            expected = listOf(
                REG_COMMAND,
                "add",
                RUN_KEY,
                "/v",
                "NzbCast",
                "/t",
                "REG_SZ",
                "/d",
                "\\\"$DEFAULT_EXECUTABLE\\\"",
                "/f",
            ),
            actual = registry.lastWriteCommand,
        )

        runKey.setEnabled(false)
        assertFalse(runKey.isEnabled())
        assertEquals(
            expected = listOf(
                REG_COMMAND,
                "delete",
                RUN_KEY,
                "/v",
                "NzbCast",
                "/f",
            ),
            actual = registry.lastWriteCommand,
        )
    }

    @Test
    fun `turning it off twice does not call delete when already absent`() {
        val registry = FakeRegistry()
        val runKey = registryRunKey(registry = registry)

        runKey.setEnabled(false)
        runKey.setEnabled(false)

        assertFalse(runKey.isEnabled())
        assertEquals(
            expected = 0,
            actual = registry.deleteCount,
        )
    }

    @Test
    fun `an app that has moved shows as off until it is turned on again`() {
        val registry = FakeRegistry()
        val original = registryRunKey(
            executable = Path("""C:\Program Files\NzbCast\NzbCast.exe"""),
            registry = registry,
        )
        original.setEnabled(true)

        val moved = registryRunKey(registry = registry)
        assertFalse(moved.isEnabled())

        moved.setEnabled(true)

        assertTrue(moved.isEnabled())
    }

    @Test
    fun `a path with spaces and non-ASCII characters is queried and stored in escaped quotes`() {
        val registry = FakeRegistry()
        val executable = Path("""C:\Users\José Smith\AppData\Local\Programs\NzbCast\NzbCast.exe""")
        val runKey = registryRunKey(
            executable = executable,
            registry = registry,
        )

        runKey.setEnabled(true)

        assertTrue(runKey.isEnabled())
        assertEquals(
            expected = listOf(
                REG_COMMAND,
                "query",
                RUN_KEY,
                "/v",
                "NzbCast",
                "/f",
                "\\\"$executable\\\"",
                "/d",
                "/e",
            ),
            actual = registry.lastQueryCommand,
        )
    }

    @Test
    fun `turning it on reports when reg add fails`() {
        val runKey = registryRunKey(registry = FakeRegistry(writable = false))

        assertFailsWith<IOException> { runKey.setEnabled(true) }
        assertFalse(runKey.isEnabled())
    }

    @Test
    fun `turning it off reports when reg delete fails`() {
        val registry = FakeRegistry()
        val runKey = registryRunKey(registry = registry)
        runKey.setEnabled(true)
        registry.writable = false

        assertFailsWith<IOException> { runKey.setEnabled(false) }
        assertTrue(runKey.isEnabled())
    }

    private fun registryRunKey(
        executable: Path = Path(DEFAULT_EXECUTABLE),
        registry: FakeRegistry,
    ) = RegistryRunKey(
        executable = executable,
        regCommand = REG_COMMAND,
        runCommand = registry::run,
    )

    private class FakeRegistry(var writable: Boolean = true) {
        var storedArgument: String? = null
        var deleteCount: Int = 0
        var lastQueryCommand: List<String>? = null
        var lastWriteCommand: List<String>? = null

        fun run(command: List<String>): CommandResult = when (command.getOrNull(1)) {
            "query" -> handleQuery(command)
            "add" -> handleAdd(command)
            "delete" -> handleDelete(command)
            else -> error("Unexpected command: $command")
        }

        private fun handleQuery(command: List<String>): CommandResult {
            lastQueryCommand = command
            val findIndex = command.indexOf("/f")
            val matches = if (findIndex >= 0) {
                storedArgument?.equals(
                    other = command[findIndex + 1],
                    ignoreCase = true,
                ) == true
            } else {
                storedArgument != null
            }

            return if (matches) SUCCESS else NOT_FOUND
        }

        private fun handleAdd(command: List<String>): CommandResult {
            lastWriteCommand = command
            if (!writable) return ACCESS_DENIED

            storedArgument = command[command.indexOf("/d") + 1]
            return SUCCESS
        }

        private fun handleDelete(command: List<String>): CommandResult {
            lastWriteCommand = command
            deleteCount++
            if (!writable) return ACCESS_DENIED

            storedArgument = null
            return SUCCESS
        }

        companion object {
            private val SUCCESS = CommandResult(
                exitCode = 0,
                output = "",
            )
            private val NOT_FOUND = CommandResult(
                exitCode = 1,
                output = "",
            )
            private val ACCESS_DENIED = CommandResult(
                exitCode = 1,
                output = "ERROR: Access is denied.",
            )
        }
    }
}
