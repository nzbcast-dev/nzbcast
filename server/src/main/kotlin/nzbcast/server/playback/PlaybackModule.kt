package nzbcast.server.playback

import io.github.carterhudson.usenet.UsenetClient
import io.github.carterhudson.usenet.ktor.StreamRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import nzbcast.server.PlaybackPreferencesStore
import nzbcast.server.Settings
import nzbcast.server.library.LibraryChanges
import nzbcast.server.playback.segments.AnimeIdIndex
import nzbcast.server.playback.segments.SegmentLookupService
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.Closeable

internal fun playbackModule(
    settings: Settings,
    streamBaseUrl: String,
    ffprobeCommand: String,
    onCreateCloseable: (Closeable) -> Unit,
): Module = module {
    single {
        BlockUsageTracker(
            blocks = settings.usenetBlocks,
            store = get(),
        ).also { tracker ->
            onCreateCloseable(Closeable { runBlocking { tracker.flush() } })
        }
    }

    single {
        val tracker = get<BlockUsageTracker>()
        UsenetClient(
            server = settings.usenet,
            fallbacks = settings.usenetBlocks.map { it.server },
            fallbackAllowed = tracker::isFallbackAllowed,
        ).also { client ->
            tracker.attachLiveSource(
                liveArticles = client::articlesFromFallbacks,
                liveBytes = client::bytesFromFallbacks,
            )
            onCreateCloseable(client)
        }
    }
    single { StreamRegistry() }
    single {
        PlaybackService(
            sources = get(),
            languages = get<PlaybackPreferencesStore>()::languages,
            usenet = get(),
            streams = get(),
            streamBaseUrl = streamBaseUrl,
            usenetServers = 1 + settings.usenetBlocks.size,
            unavailable = get(),
            parallelAttempts = settings.tuning.parallelAttempts,
            animeSeasons = get(),
            behavior = get<PlaybackPreferencesStore>()::behavior,
            seriesTracks = get(),
            stats = getOrNull(),
        )
    }
    single {
        MediaProbe(
            streams = get(),
            streamBaseUrl = streamBaseUrl,
            ffprobeCommand = ffprobeCommand,
            probeTimeout = settings.tuning.probeTimeout,
            stats = getOrNull(),
        ).also(onCreateCloseable)
    }
    single {
        val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        onCreateCloseable(Closeable { refreshScope.cancel() })
        SegmentLookupService(
            tmdb = get(),
            http = get(),
            animeListCacheFile = settings.libraryFile.resolveSibling(AnimeIdIndex.ANIME_LIST_CACHE_FILE_NAME),
            refreshScope = refreshScope,
            animeSeasons = get(),
            userAgent = settings.userAgents.segments,
        )
    }
    single {
        PlayabilityCheck(
            trending = get(),
            tmdb = get(),
            store = get(),
            check = get<PlaybackService>()::check,
            onChanged = get<LibraryChanges>()::emit,
            animeSeasons = get(),
        )
    }
}
