package nzbcast.server.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nzbcast.server.Settings
import nzbcast.server.environmentIn
import nzbcast.server.logs.LogBuffer
import nzbcast.server.runServerLoop
import org.koin.dsl.module
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ProbeDuringShutdownTest {
    @Test
    fun `a probe cut off as the server stops does not blame the release`() {
        val port = ServerSocket(0).use { it.localPort }
        val probing = CompletableDeferred<Unit>()
        // Like ffprobe, it reads from the server and fails once the server no longer answers. Before a failure is the
        // release's, ffprobe is asked for its version, which the wait stands in for.
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = "http://127.0.0.1:$port",
            runProbe = { _, _ ->
                probing.complete(Unit)
                while (isListening(port)) delay(10.milliseconds)
                delay(200.milliseconds)
                null
            },
        )

        val stopping = AtomicBoolean(false)
        val activeReload = AtomicReference<CompletableDeferred<Unit>?>(null)

        val server = thread {
            runServerLoop(
                initialSettings = Settings.fromEnvironment(environmentIn(createTempDirectory())),
                logs = LogBuffer(),
                stopping = stopping,
                activeReload = activeReload,
                port = port,
                ffprobeCommand = FFPROBE,
                frontendModules = listOf(module { single { probe } }),
                frontend = {},
            )
        }

        val result = runBlocking {
            withTimeout(20.seconds) {
                while (!isListening(port)) delay(10.milliseconds)
                val caller = async(Dispatchers.Default) { runCatching { probe.media("id") } }
                probing.await()

                stopping.set(true)
                activeReload.get()!!.complete(Unit)
                caller.await()
            }
        }
        server.join()

        assertIs<CancellationException>(result.exceptionOrNull())
    }

    private fun isListening(port: Int): Boolean = try {
        Socket("127.0.0.1", port).close()
        true
    } catch (_: IOException) {
        false
    }
}
