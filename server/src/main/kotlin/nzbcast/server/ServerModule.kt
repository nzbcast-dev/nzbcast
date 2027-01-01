package nzbcast.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import nzbcast.api.FrontendSettings
import nzbcast.api.NzbCore
import nzbcast.server.access.Access
import nzbcast.server.catalog.catalogModule
import nzbcast.server.library.libraryModule
import nzbcast.server.playback.NextEpisodePrewarmer
import nzbcast.server.playback.playbackModule
import nzbcast.server.settings.testing.NntpProbe
import nzbcast.server.settings.testing.UsenetNntpProbe
import nzbcast.server.settings.writePlaybackPreferences
import nzbcast.server.sources.sourcesModule
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.Closeable

/** Root Koin module for `:server`, wiring storage, catalog, sources, playback, HTTP, and [NzbCore]. */
fun serverModule(
    settings: Settings,
    access: Access,
    ffprobeCommand: String,
    port: Int = SERVER_PORT,
    onCreateCloseable: (Closeable) -> Unit = {},
): Module = module {
    includes(
        libraryModule(settings),
        catalogModule(
            settings = settings,
            onCreateCloseable = onCreateCloseable,
        ),
        sourcesModule(settings),
        playbackModule(
            settings = settings,
            streamBaseUrl = "http://127.0.0.1:$port",
            ffprobeCommand = ffprobeCommand,
            onCreateCloseable = onCreateCloseable,
        ),
    )

    single {
        PlaybackPreferencesStore(
            initialLanguages = settings.languages,
            initialBehavior = PlaybackBehavior(
                enableNextEpisodeAutoPlay = settings.nextEpisodeAutoPlay,
                hidePlayedInLatest = settings.hidePlayedInLatest,
                rememberAudioSelections = settings.rememberAudioSelections,
                rememberSubtitleSelections = settings.rememberSubtitleSelections,
            ),
            persist = { languages, behavior ->
                writePlaybackPreferences(
                    file = settings.environmentFile,
                    languages = languages,
                    behavior = behavior,
                )
            },
        )
    }
    single {
        HttpClient(CIO) {
            expectSuccess = true
            install(HttpTimeout)
            install(ContentNegotiation) {
                json(
                    json = LenientJson,
                    contentType = ContentType.Any,
                )
            }
        }.also(onCreateCloseable)
    }
    single<NntpProbe> { UsenetNntpProbe() }
    single<NzbCore> {
        val prewarmer = if (settings.prewarmNextEpisode) {
            val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            onCreateCloseable(Closeable { backgroundScope.cancel() })
            NextEpisodePrewarmer(
                catalog = get(),
                sources = get(),
                scope = backgroundScope,
                prewarmFraction = settings.tuning.prewarmFraction,
            )
        } else {
            null
        }
        ServerCore(
            catalog = get(),
            progress = get(),
            myList = get(),
            playback = get(),
            sources = get(),
            seriesReleaseGroups = get(),
            streams = get(),
            mediaProbe = get(),
            access = access,
            playbackPreferences = get(),
            displayPreferences = get(),
            segmentLookup = get(),
            nextEpisodePrewarmer = prewarmer,
            changes = get(),
            clampReleaseGroups = settings.clampReleaseGroups,
            externalSegmentsEnabled = settings.externalSegmentsEnabled,
            frontendSettings = FrontendSettings(
                serverName = settings.serverName,
                animeLibraryEnabled = settings.animeLibraryEnabled,
                externalSegmentsEnabled = settings.externalSegmentsEnabled,
                fallbackOutroEnabled = settings.fallbackOutroEnabled,
                metadataUserAgent = settings.userAgents.metadata,
            ),
            animeSeasons = get(),
            seriesTracks = get(),
        )
    }
}
