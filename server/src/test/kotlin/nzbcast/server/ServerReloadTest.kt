package nzbcast.server

import kotlinx.coroutines.CompletableDeferred
import nzbcast.server.logs.LogBuffer
import nzbcast.server.playback.FFPROBE
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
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
        val logs = LogBuffer()
        val env = mapOf(
            "NZBCAST_CONFIG_DIR" to dir.toString(),
            "NZBCAST_DATA_DIR" to dir.toString(),
        )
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
    }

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
