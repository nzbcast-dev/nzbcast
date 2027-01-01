package nzbcast.server

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.Route
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nzbcast.api.NzbCore
import nzbcast.server.access.Access
import nzbcast.server.access.readOrCreateSecret
import nzbcast.server.logs.LogBuffer
import nzbcast.server.logs.configureLogging
import nzbcast.server.playback.FFPROBE
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val logger = KotlinLogging.logger {}
private const val SHUTDOWN_THREAD_NAME = "nzbcast-shutdown"

/** The server's own probes reach its streams on loopback, so the port is fixed here rather than by the frontend. */
const val SERVER_PORT = 8700

/** Wait briefly after responding to a settings save so the browser receives the page before reload. */
private val RELOAD_DELAY = 1.seconds

/** Upper bound for the shutdown hook to wait on `server.stop(...)` and cleanup before letting the JVM exit. */
private const val SHUTDOWN_WAIT_SECONDS = 8L

/**
 * Runs the server with a frontend, such as Jellyfin's API, and blocks until it stops. The frontend's routes sit
 * beside the server's own (/stream, /settings, /logs, /health) and reach the server through [NzbCore]. Saving
 * settings reloads the server in place, so no external supervisor is required. [ffprobeCommand] is a path when an app
 * brings its own ffprobe; otherwise the one on `PATH` runs.
 */
fun runNzbcast(
    ffprobeCommand: String = FFPROBE,
    frontendModules: List<Module> = emptyList(),
    frontend: Route.(NzbCore) -> Unit,
) {
    val firstSettings = Settings.fromEnvironment()
    val logging = configureLogging(firstSettings.libraryFile.resolveSibling(LOG_FILE_NAME))
    Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
        logger.error(failure) { "Uncaught exception on ${thread.name}" }
    }
    val stopping = AtomicBoolean(false)
    val stopped = CountDownLatch(1)
    val activeReload = AtomicReference<CompletableDeferred<Unit>?>(null)
    val shutdownHook = Thread(
        {
            stopping.set(true)
            activeReload.get()?.complete(Unit)
            stopped.await(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)
        },
        SHUTDOWN_THREAD_NAME,
    )
    Runtime.getRuntime().addShutdownHook(shutdownHook)
    try {
        runServerLoop(
            initialSettings = firstSettings,
            logs = logging.logs,
            stopping = stopping,
            activeReload = activeReload,
            port = SERVER_PORT,
            ffprobeCommand = ffprobeCommand,
            frontendModules = frontendModules,
            frontend = frontend,
        )
    } catch (failure: Throwable) {
        logger.error(failure) { "Server stopped unexpectedly" }
        throw failure
    } finally {
        logging.close()
        stopped.countDown()
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook)
        } catch (_: IllegalStateException) {
            // JVM shutdown is already in progress.
        }
    }
}

internal fun runServerLoop(
    initialSettings: Settings,
    logs: LogBuffer,
    stopping: AtomicBoolean,
    activeReload: AtomicReference<CompletableDeferred<Unit>?>,
    port: Int,
    ffprobeCommand: String,
    reloadSettings: () -> Settings = Settings::fromEnvironment,
    reloadDelay: Duration = RELOAD_DELAY,
    frontendModules: List<Module> = emptyList(),
    frontend: Route.(NzbCore) -> Unit,
) {
    var settings = initialSettings
    while (!stopping.get()) {
        val reload = CompletableDeferred<Unit>()
        activeReload.set(reload)
        val access = Access(
            password = settings.password,
            secret = readOrCreateSecret(settings.libraryFile.resolveSibling(SECRET_FILE_NAME)),
        )
        val closeables = CopyOnWriteArrayList<Closeable>()
        val server = embeddedServer(
            factory = CIO,
            port = port,
        ) {
            configureServer(
                dependencies = module {
                    includes(
                        serverModule(
                            settings = settings,
                            access = access,
                            port = port,
                            ffprobeCommand = ffprobeCommand,
                            onCreateCloseable = { closeables += it },
                        ),
                    )
                    includes(frontendModules)
                    single { logs }
                },
                settings = settings,
                access = access,
                restart = {
                    CoroutineScope(Dispatchers.Default).launch {
                        delay(reloadDelay)
                        reload.complete(Unit)
                    }
                },
                frontend = frontend,
            )
        }.start(wait = false)
        runBlocking { reload.await() }
        server.stop(
            gracePeriodMillis = 1_000,
            timeoutMillis = 5_000,
        )
        closeables.forEach { closeable ->
            try {
                closeable.close()
            } catch (_: Exception) {
                // Best-effort cleanup on reload or shutdown.
            }
        }
        if (!stopping.get()) {
            logger.info { "Reloading settings" }
            settings = reloadSettings()
        }
    }
}
