package nzbcast.server.catalog

import nzbcast.server.Settings
import nzbcast.server.catalog.omdb.OmdbClient
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.library.LibraryChanges
import nzbcast.server.library.PlayabilityStore
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.Closeable

internal fun catalogModule(
    settings: Settings,
    onCreateCloseable: (Closeable) -> Unit,
): Module = module {
    single { LibraryChanges() }
    single {
        TmdbClient(
            http = TmdbClient.httpClient(
                readToken = settings.tmdbReadToken,
                userAgent = settings.userAgents.metadata,
            ),
            artworkLanguage = settings.languages.audio?.code?.takeIf { settings.matchArtworkLanguage },
        ).also(onCreateCloseable)
    }
    single { TitleListCache() }
    single {
        TrendingTitles(
            tmdb = get(),
            region = settings.region,
            sources = settings.trendingSources,
            hidden = get<PlayabilityStore>()::hidden,
            onRefresh = get<LibraryChanges>()::emit,
        )
    }
    settings.omdbApiKey?.let { apiKey ->
        single {
            OmdbClient(
                apiKey = apiKey,
                http = get(),
                store = get(),
                userAgent = settings.userAgents.metadata,
            )
        }
    }
    single {
        AnimeSeasonResolver(
            tmdb = get(),
            enabled = settings.seasonalAnimeEnabled,
        )
    }
    single {
        CatalogService(
            tmdb = get(),
            omdb = getOrNull(),
            progress = get(),
            myList = get(),
            unavailable = get(),
            trendingTitles = get(),
            titleLists = get(),
            animeSeasons = get(),
        )
    }
}
