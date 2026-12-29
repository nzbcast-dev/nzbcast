package nzbcast.server.playback

import io.github.carterhudson.usenet.UsenetClient
import io.github.carterhudson.usenet.ktor.StreamRegistry
import nzbcast.server.Settings
import nzbcast.server.library.LibraryChanges
import nzbcast.server.playback.segments.SegmentLookupService
import nzbcast.server.sources.LanguagePreferencesStore
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.Closeable

internal fun playbackModule(
    settings: Settings,
    streamBaseUrl: String,
    onCreateCloseable: (Closeable) -> Unit,
): Module = module {
    single {
        UsenetClient(
            server = settings.usenet,
            fallbacks = settings.usenetBlocks.map { it.server },
        ).also(onCreateCloseable)
    }
    single { StreamRegistry() }
    single {
        PlaybackService(
            sources = get(),
            languages = get<LanguagePreferencesStore>()::current,
            usenet = get(),
            streams = get(),
            streamBaseUrl = streamBaseUrl,
            usenetServers = 1 + settings.usenetBlocks.size,
            unavailable = get(),
            parallelAttempts = settings.tuning.parallelAttempts,
        )
    }
    single {
        MediaProbe(
            streams = get(),
            streamBaseUrl = streamBaseUrl,
            probeTimeout = settings.tuning.probeTimeout,
        ).also(onCreateCloseable)
    }
    single {
        SegmentLookupService(
            tmdb = get(),
            http = get(),
        )
    }
    single {
        PlayabilityCheck(
            trending = get(),
            tmdb = get(),
            store = get(),
            check = get<PlaybackService>()::check,
            onChanged = get<LibraryChanges>()::emit,
        )
    }
}
