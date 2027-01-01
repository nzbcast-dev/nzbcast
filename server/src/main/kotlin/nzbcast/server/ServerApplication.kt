package nzbcast.server

import io.github.carterhudson.usenet.UsenetClient
import io.github.carterhudson.usenet.ktor.streamRoutes
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopPreparing
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.header
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import nzbcast.api.NzbCore
import nzbcast.server.access.Access
import nzbcast.server.access.knownHostsOnly
import nzbcast.server.access.passwordRequired
import nzbcast.server.catalog.TrendingTitles
import nzbcast.server.logs.LogBuffer
import nzbcast.server.logs.LogRoutes
import nzbcast.server.logs.RequestTraceToggle
import nzbcast.server.logs.reportFailures
import nzbcast.server.logs.traceRequests
import nzbcast.server.playback.BlockUsageTracker
import nzbcast.server.playback.MediaProbe
import nzbcast.server.playback.PlayabilityCheck
import nzbcast.server.settings.PasswordSetupRoutes
import nzbcast.server.settings.ROUTE_HEALTH
import nzbcast.server.settings.ROUTE_SETTINGS
import nzbcast.server.settings.SettingsRoutes
import nzbcast.server.settings.page.SignInRoutes
import nzbcast.server.settings.restartSoon
import nzbcast.server.settings.settingsRoutesModule
import nzbcast.server.settings.testing.SettingsTestRoutes
import nzbcast.server.stats.StatsCollector
import nzbcast.server.stats.StatsRoutes
import nzbcast.server.stats.statsModule
import org.koin.core.module.Module
import org.koin.ktor.ext.getKoin
import org.koin.ktor.plugin.Koin
import java.util.UUID

private const val HEALTH_OK = "ok"
private const val HEALTH_UNCONFIGURED = "unconfigured"
private const val ROUTE_ROOT = "/"
internal const val HEADER_BOOT_ID = "X-NzbCast-Boot-Id"

/** Configures Ktor plugins, server routes, background loops, and the mounted [frontend] on this [Application]. */
fun Application.configureServer(
    dependencies: Module,
    settings: Settings,
    access: Access,
    bootId: String = UUID.randomUUID().toString(),
    restart: () -> Unit = ::restartSoon,
    frontend: Route.(NzbCore) -> Unit = {},
) {
    install(Koin) {
        modules(
            settingsRoutesModule(
                settings = settings,
                access = access,
                bootId = bootId,
                restart = restart,
            ),
            statsModule(settings = settings),
            dependencies,
        )
    }
    install(ContentNegotiation) { json() }
    install(WebSockets)
    knownHostsOnly(settings.hostNames)
    reportFailures()
    val requestTrace = getKoin().get<RequestTraceToggle>()
    traceRequests(enabled = { requestTrace.enabled })

    routing {
        val koin = application.getKoin()
        // "unconfigured" while a required setting is missing, for a frontend to point the viewer at the settings page.
        get(ROUTE_HEALTH) {
            call.response.header(
                name = HEADER_BOOT_ID,
                value = bootId,
            )
            call.respondText(if (settings.missing.isEmpty()) HEALTH_OK else HEALTH_UNCONFIGURED)
        }
        // First run: until a password is set, the settings page asks only for one and the logs wait for it.
        if (!access.isPasswordSet) koin.get<PasswordSetupRoutes>().mount(this)
        if (access.isPasswordSet) koin.get<SignInRoutes>().mount(this)
        passwordRequired(access) {
            if (access.isPasswordSet) {
                koin.get<SettingsRoutes>().mount(this)
                koin.get<SettingsTestRoutes>().mount(this)
                koin.get<StatsRoutes>().mount(this)
            }
            if (koin.getOrNull<LogBuffer>() != null) koin.get<LogRoutes>().mount(this)
        }
        koin.getOrNull<UsenetClient>()
            ?.let { client ->
                val statsCollector = koin.get<StatsCollector>()
                streamRoutes(
                    registry = koin.get(),
                    client = client,
                    onBytesSent = statsCollector::recordStreamBytes,
                )
                launch(Dispatchers.IO) {
                    statsCollector.runSamplingLoop(
                        usenetPoolBytes = { client.poolStats().map { it.bytes } },
                    )
                }
                if (settings.usenetBlocks.isNotEmpty()) {
                    koin.getOrNull<BlockUsageTracker>()?.let { tracker -> launch { tracker.runFlushLoop() } }
                }
            }

        // Needs no settings, so it runs before setup is finished too.
        koin.getOrNull<MediaProbe>()?.let { probe ->
            launch { probe.reportIfUnusable() }

            // ffprobe reads its streams from this server. Cut off as the server stops, it would fail as if the release
            // were bad, so probes are cancelled as soon as the server begins to stop.
            application.monitor.subscribe(ApplicationStopPreparing) { probe.close() }
        }

        if (settings.missing.isEmpty()) {
            if (settings.playabilityCheckEnabled) {
                koin.getOrNull<PlayabilityCheck>()?.let { check -> launch { check.run() } }
            }
            koin.getOrNull<TrendingTitles>()?.let { trending -> launch { trending.runRefreshLoop() } }
        }
        // None without the server's services, as in tests.
        koin.getOrNull<NzbCore>()?.let { core -> frontend(core) }
        // The settings page is the server's only page of its own, so the bare address opens it.
        get(ROUTE_ROOT) { call.respondRedirect(ROUTE_SETTINGS) }
    }
}
