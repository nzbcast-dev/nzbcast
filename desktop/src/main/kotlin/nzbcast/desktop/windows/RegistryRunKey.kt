package nzbcast.desktop.windows

import nzbcast.desktop.APP_NAME
import nzbcast.desktop.LoginItem
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.Path

private const val ENV_SYSTEM_ROOT = "SystemRoot"
private const val REG_RELATIVE_PATH = """System32\reg.exe"""
private const val FALLBACK_REG_COMMAND = "reg"

private const val ACTION_QUERY = "query"
private const val ACTION_ADD = "add"
private const val ACTION_DELETE = "delete"

private const val RUN_KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""
private const val VALUE_TYPE = "REG_SZ"

private const val FLAG_VALUE = "/v"
private const val FLAG_FIND = "/f"
private const val FLAG_DATA_ONLY = "/d"
private const val FLAG_EXACT = "/e"
private const val FLAG_TYPE = "/t"
private const val FLAG_DATA = "/d"
private const val FLAG_FORCE = "/f"

/** Starts the app at login through the current user's Windows Registry Run key, pointing at [executable]. */
internal class RegistryRunKey(
    executable: Path,
    private val regCommand: String = defaultRegCommand(),
    private val runCommand: (List<String>) -> CommandResult = ::runProcess,
) : LoginItem {
    /** Escaped quotes survive Windows command-line parsing so `reg` receives literal quotes around the path. */
    private val registryDataArgument = "\\\"$executable\\\""

    /**
     * False when the key points to another path, so a moved app shows as off and can be turned on again.
     * Matches via `/f <data> /d /e` rather than parsing stdout, because `reg.exe` writes piped output in the OEM code
     * page and would corrupt non-ASCII paths.
     */
    override fun isEnabled(): Boolean = runReg(
        action = ACTION_QUERY,
        FLAG_FIND,
        registryDataArgument,
        FLAG_DATA_ONLY,
        FLAG_EXACT,
    ).exitCode == 0

    override fun setEnabled(enabled: Boolean) {
        if (enabled) add() else delete()
    }

    private fun add() {
        runReg(
            action = ACTION_ADD,
            FLAG_TYPE,
            VALUE_TYPE,
            FLAG_DATA,
            registryDataArgument,
            FLAG_FORCE,
        ).throwIfFailed(action = ACTION_ADD)
    }

    private fun delete() {
        if (runReg(action = ACTION_QUERY).exitCode != 0) return

        runReg(
            action = ACTION_DELETE,
            FLAG_FORCE,
        ).throwIfFailed(action = ACTION_DELETE)
    }

    private fun runReg(
        action: String,
        vararg arguments: String,
    ): CommandResult = runCommand(
        listOf(
            regCommand,
            action,
            RUN_KEY,
            FLAG_VALUE,
            APP_NAME,
        ) + arguments,
    )

    private fun CommandResult.throwIfFailed(action: String) {
        if (exitCode == 0) return

        throw IOException("reg $action exited with $exitCode: ${output.trim()}")
    }
}

private fun defaultRegCommand(systemRoot: String? = System.getenv(ENV_SYSTEM_ROOT)): String {
    if (systemRoot.isNullOrBlank()) return FALLBACK_REG_COMMAND

    return Path(systemRoot, REG_RELATIVE_PATH).toString()
}
