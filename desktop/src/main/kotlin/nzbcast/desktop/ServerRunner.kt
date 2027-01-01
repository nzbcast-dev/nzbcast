package nzbcast.desktop

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nzbcast.server.SERVER_PORT
import java.net.BindException
import kotlin.concurrent.thread

private val logger = KotlinLogging.logger {}
private const val SERVER_THREAD_NAME = "nzbcast-server"
private const val MAX_REASON_LENGTH = 80

/**
 * Runs the server on its own thread and reports how it is doing. [runServer] blocks until the server stops and calls
 * its argument each time the server starts listening.
 */
class ServerRunner(private val runServer: (onStarted: () -> Unit) -> Unit) {
    private val mutableState = MutableStateFlow<ServerState>(ServerState.Starting)
    val state: StateFlow<ServerState> = mutableState.asStateFlow()

    /** Starts the server on a daemon thread, so it never outlives the menu that controls it. */
    fun start() {
        thread(
            name = SERVER_THREAD_NAME,
            isDaemon = true,
            block = ::runUntilStopped,
        )
    }

    private fun runUntilStopped() {
        try {
            runServer { mutableState.value = ServerState.Running }
        } catch (failure: Throwable) {
            val reason = failure.menuReason()
            logger.error(failure) { "$APP_NAME is not running: $reason" }
            mutableState.value = ServerState.Failed(reason = reason)
        }
    }
}

private fun Throwable.menuReason(): String {
    val rootCause = generateSequence(this) { it.cause }.last()
    if (rootCause is BindException) return "port $SERVER_PORT is already in use"

    return rootCause
        .toString()
        .lineSequence()
        .first()
        .take(MAX_REASON_LENGTH)
}
