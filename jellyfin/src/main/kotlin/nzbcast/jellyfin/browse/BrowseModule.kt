package nzbcast.jellyfin.browse

import nzbcast.jellyfin.browse.genres.GenreRoutes
import nzbcast.jellyfin.browse.images.HttpImageFetcher
import nzbcast.jellyfin.browse.images.ImageFetcher
import nzbcast.jellyfin.browse.images.ImageRoutes
import nzbcast.jellyfin.browse.search.SearchRoutes
import org.koin.core.module.Module
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

internal val browseModule: Module = module {
    singleOf(::HttpImageFetcher) { bind<ImageFetcher>() }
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
