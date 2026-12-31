package nzbcast.server.sources

import nzbcast.server.PlaybackPreferencesStore
import nzbcast.server.Settings
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.time.Duration.Companion.seconds

internal fun sourcesModule(settings: Settings): Module = module {
    single {
        SourceService(
            tmdb = get(),
            indexers = settings.indexers.map { indexer ->
                NewznabClient(
                    http = get(),
                    baseUrl = indexer.url,
                    apiKey = indexer.apiKey,
                    timeout = indexer.timeoutSeconds.seconds,
                    queryUserAgent = settings.userAgents.indexerQueryFor(indexer.queryUserAgent),
                    grabUserAgent = settings.userAgents.indexerGrabFor(indexer.grabUserAgent),
                )
            },
            language = { get<PlaybackPreferencesStore>().languages().audio },
            failedReleases = get(),
            seriesReleaseGroups = get(),
            clampReleaseGroups = settings.clampReleaseGroups,
            ranking = settings.ranking,
            animeSeasons = get(),
            seriesTracks = get(),
            rememberAudioSelections = { get<PlaybackPreferencesStore>().behavior().rememberAudioSelections },
            stats = getOrNull(),
        )
    }
}
