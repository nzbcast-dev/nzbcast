package nzbcast.server

import io.ktor.client.HttpClient
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.isActive
import nzbcast.api.NzbCore
import nzbcast.server.logs.LogBuffer
import nzbcast.server.playback.FFPROBE
import org.koin.ktor.ext.getKoin
import java.net.BindException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Path
import java.sql.SQLException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.createDirectory
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class ServerReloadTest {
    @Test
    fun `reload stops cleanly, rebinds the same port, and serves updated settings`() {
        val dir = createTempDirectory()
        val envFile = dir.resolve("server.env")
        envFile.writeText("")
        val port = ServerSocket(0).use { it.localPort }
        val stopping = AtomicBoolean(false)
        val activeReload = AtomicReference<CompletableDeferred<Unit>?>(null)
        val reloaded = CompletableDeferred<Unit>()
        val startCount = AtomicInteger()
        val logs = LogBuffer()
        val env = environmentIn(dir)
        val thread = Thread {
            runServerLoop(
                initialSettings = Settings.fromEnvironment(env),
                logs = logs,
                stopping = stopping,
                activeReload = activeReload,
                port = port,
                ffprobeCommand = FFPROBE,
                reloadSettings = {
                    Settings.fromEnvironment(env).also { reloaded.complete(Unit) }
                },
                reloadDelay = 0.milliseconds,
                onStarted = { startCount.incrementAndGet() },
                frontend = {},
            )
        }
        thread.start()

        try {
            val firstHealth = awaitHealth(port)
            assertEquals(
                expected = "unconfigured",
                actual = firstHealth.body,
            )
            assertTrue(firstHealth.bootId.isNotBlank())

            envFile.writeText(
                listOf(
                    "TMDB_READ_TOKEN=token",
                    "NEWZNAB_URL=https://indexer.example/api",
                    "NEWZNAB_API_KEY=key",
                    "USENET_HOST=news.example.com",
                ).joinToString("\n"),
            )
            activeReload.get()?.complete(Unit)
            reloaded.getBlocking(timeoutMillis = 10_000)

            val reloadedHealth = awaitHealth(port)
            assertEquals(
                expected = "ok",
                actual = reloadedHealth.body,
            )
            assertTrue(reloadedHealth.bootId.isNotBlank())
            assertNotEquals(
                illegal = firstHealth.bootId,
                actual = reloadedHealth.bootId,
            )
        } finally {
            stopping.set(true)
            activeReload.get()?.complete(Unit)
            thread.join(10_000)
        }
        assertTrue(!thread.isAlive, "server loop should exit cleanly when stopping is set")

        assertEquals(
            expected = 2,
            actual = startCount.get(),
            message = "should report the first start and the reload",
        )
    }

    @Test
    fun `a port in use fails the start and shuts down what was set up for it`() {
        val startCount = AtomicInteger()
        val applicationStopped = AtomicBoolean(false)
        val httpClient = AtomicReference<HttpClient>()

        ServerSocket(0).use { occupied ->
            assertFailsWith<BindException> {
                runServerLoopToFailure(
                    dir = createTempDirectory(),
                    port = occupied.localPort,
                    onStarted = { startCount.incrementAndGet() },
                    frontend = {
                        application.monitor.subscribe(ApplicationStopped) { applicationStopped.set(true) }
                        httpClient.set(application.getKoin().get())
                    },
                )
            }
        }

        assertEquals(
            expected = 0,
            actual = startCount.get(),
        )
        assertTrue(applicationStopped.get())
        assertFalse(httpClient.get().isActive)
    }

    @Test
    fun `a library that cannot be opened is the failure reported`() {
        val dir = createTempDirectory()
        dir.resolve(LIBRARY_FILE_NAME).createDirectory()

        val failure = assertFails {
            runServerLoopToFailure(
                dir = dir,
                port = ServerSocket(0).use { it.localPort },
            )
        }

        val rootCause = generateSequence(failure) { it.cause }.last()
        assertIs<SQLException>(rootCause)
    }

    private fun runServerLoopToFailure(
        dir: Path,
        port: Int,
        onStarted: () -> Unit = {},
        frontend: Route.(NzbCore) -> Unit = {},
    ) = runServerLoop(
        initialSettings = Settings.fromEnvironment(environmentIn(dir)),
        logs = LogBuffer(),
        stopping = AtomicBoolean(false),
        activeReload = AtomicReference(null),
        port = port,
        ffprobeCommand = FFPROBE,
        onStarted = onStarted,
        frontend = frontend,
    )

    private class HealthResponse(
        val body: String,
        val bootId: String,
    )

    private fun awaitHealth(port: Int): HealthResponse {
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            try {
                val connection = URI("http://127.0.0.1:$port/health").toURL().openConnection() as HttpURLConnection
                connection.connectTimeout = 500
                connection.readTimeout = 500
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val bootId = connection.getHeaderField(HEADER_BOOT_ID).orEmpty()
                return HealthResponse(
                    body = body,
                    bootId = bootId,
                )
            } catch (error: Exception) {
                if (System.currentTimeMillis() >= deadline) throw error
                Thread.sleep(50)
            }
        }
    }

    private fun CompletableDeferred<Unit>.getBlocking(timeoutMillis: Long) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!isCompleted) {
            if (System.currentTimeMillis() >= deadline) error("Timed out waiting for reload")
            Thread.sleep(25)
        }
    }
}
