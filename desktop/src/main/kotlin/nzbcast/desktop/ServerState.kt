package nzbcast.desktop

/** What the menu says about the server. */
sealed interface ServerState {
    data object Starting : ServerState

    data object Running : ServerState

    /** The server stopped or never started; [reason] is short enough for a menu. */
    data class Failed(val reason: String) : ServerState
}
