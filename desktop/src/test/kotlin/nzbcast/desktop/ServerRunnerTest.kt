package nzbcast.desktop

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.BindException
import java.nio.file.AccessDeniedException
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class ServerRunnerTest {
    @Test
    fun `it is starting until the server listens, then running`() {
        val mayListen = CountDownLatch(1)
        val mayStop = CountDownLatch(1)
        val runner = ServerRunner { onStarted ->
            mayListen.await()
            onStarted()
            mayStop.await()
        }

        runner.start()
        assertEquals(
            expected = ServerState.Starting,
            actual = runner.state.value,
        )

        mayListen.countDown()
        runner.awaitState(ServerState.Running)
        mayStop.countDown()
    }

    @Test
    fun `a port in use is named as the reason`() {
        val runner = ServerRunner { throw BindException("Address already in use") }

        runner.start()

        runner.awaitState(ServerState.Failed(reason = "port 8700 is already in use"))
    }

    @Test
    fun `a server that fails while running is no longer shown as running`() {
        val runner = ServerRunner { onStarted ->
            onStarted()
            error("disk full")
        }

        runner.start()

        runner.awaitState(ServerState.Failed(reason = "java.lang.IllegalStateException: disk full"))
    }

    @Test
    fun `the reason is the first line of what went wrong underneath`() {
        val runner = ServerRunner {
            throw IllegalStateException(
                "Could not create the library",
                AccessDeniedException("library.db\ndetails"),
            )
        }

        runner.start()

        runner.awaitState(ServerState.Failed(reason = "java.nio.file.AccessDeniedException: library.db"))
    }

    private fun ServerRunner.awaitState(expected: ServerState) = runBlocking {
        withTimeout(5.seconds) { state.first { it == expected } }
    }
}
