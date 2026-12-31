package nzbcast.jellyfin.browse

import nzbcast.api.NzbCore
import nzbcast.jellyfin.browse.genres.GenreRoutes
import nzbcast.jellyfin.browse.images.HttpImageFetcher
import nzbcast.jellyfin.browse.images.ImageFetcher
import nzbcast.jellyfin.browse.images.ImageRoutes
import nzbcast.jellyfin.browse.search.SearchRoutes
import org.koin.core.module.Module
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

internal val browseModule: Module = module {
    single<ImageFetcher> {
        HttpImageFetcher(
            httpClient = get(),
            userAgent = get<NzbCore>().frontendSettings().metadataUserAgent,
        )
    }
    singleOf(::BrowseCatalog)
    singleOf(::TitleLists)

    singleOf(::LibraryRoutes)
    singleOf(::GenreRoutes)
    singleOf(::SearchRoutes)
    singleOf(::ShowRoutes)
    singleOf(::SimilarRoutes)
    singleOf(::ImageRoutes)
    singleOf(::BrowseRoutes)
    singleOf(::ContinueRoutes)
    singleOf(::SuggestionsRoutes)
}
