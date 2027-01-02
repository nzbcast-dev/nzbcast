package nzbcast.server

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import nzbcast.server.access.Access
import nzbcast.server.access.readOrCreateSecret
import nzbcast.server.playback.FFPROBE
import nzbcast.server.playback.MediaProbe
import org.koin.dsl.koinApplication
import org.slf4j.LoggerFactory
import java.io.Closeable
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private const val MISSING_FFPROBE = "/no/such/ffprobe"

class FirstRunTest {
    private val data = createTempDirectory()
    private val settings = Settings.fromEnvironment(
        mapOf(
            "HOME" to "/nonexistent",
            "NZBCAST_DATA_DIR" to data.toString(),
            "NZBCAST_CONFIG_DIR" to data.resolve("config").toString(),
        ),
    )
    private val access = Access(
        password = settings.password,
        secret = readOrCreateSecret(data.resolve("secret.key")),
    )

    @Test
    fun `a first run with nothing set starts the real services and asks for a password`() = testApplication {
        application {
            configureServer(
                dependencies = serverModule(
                    settings = settings,
                    access = access,
                    ffprobeCommand = FFPROBE,
                ),
                settings = settings,
                access = access,
                frontend = { core ->
                    get("/frontend") { call.respondText("signed in without a token: ${core.isSignedIn(null)}") }
                },
            )
        }
        assertEquals("unconfigured", client.get("/health").bodyAsText())
        assertTrue("Set a password first" in client.get("/settings").bodyAsText())
        assertEquals("signed in without a token: false", client.get("/frontend").bodyAsText())
    }

    @Test
    fun `a first run without ffprobe logs the command that failed`() {
        val firstError = CompletableDeferred<String>()
        val appender = object : AppenderBase<ILoggingEvent>() {
            override fun append(event: ILoggingEvent) {
                firstError.complete(event.formattedMessage)
            }
        }
        val logger = LoggerFactory.getLogger(MediaProbe::class.java) as Logger
        appender.start()
        logger.addAppender(appender)

        try {
            testApplication {
                application {
                    configureServer(
                        dependencies = serverModule(
                            settings = settings,
                            access = access,
                            ffprobeCommand = MISSING_FFPROBE,
                        ),
                        settings = settings,
                        access = access,
                        frontend = {},
                    )
                }
                startApplication()

                // Off the test dispatcher, whose virtual time would end the wait at once.
                val error = withContext(Dispatchers.IO) {
                    withTimeout(10.seconds) { firstError.await() }
                }
                assertTrue(MISSING_FFPROBE in error)
            }
        } finally {
            logger.detachAppender(appender)
            appender.stop()
        }
    }

    @Test
    fun `serverModule installs HttpTimeout on the shared HttpClient`() {
        val closeables = mutableListOf<Closeable>()
        val koin = koinApplication {
            modules(
                serverModule(
                    settings = settings,
                    access = access,
                    ffprobeCommand = FFPROBE,
                    onCreateCloseable = closeables::add,
                ),
            )
        }.koin

        try {
            assertNotNull(koin.get<HttpClient>().pluginOrNull(HttpTimeout))
        } finally {
            koin.close()
            closeables.forEach(Closeable::close)
        }
    }
}
