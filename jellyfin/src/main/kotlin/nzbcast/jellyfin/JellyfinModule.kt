package nzbcast.jellyfin

import nzbcast.jellyfin.browse.BrowseCatalog
import nzbcast.jellyfin.browse.HttpImageFetcher
import nzbcast.jellyfin.browse.ImageFetcher
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.playback.PickedStreams
import nzbcast.jellyfin.userdata.UserMarks
import org.koin.core.module.Module
import org.koin.dsl.module

/** Koin module for the Jellyfin frontend; expects [nzbcast.api.NzbCore] and Ktor [io.ktor.client.HttpClient]. */
val jellyfinModule: Module = module {
    single { ItemImages() }
    single<ImageFetcher> { HttpImageFetcher(httpClient = get()) }
    single {
        BrowseCatalog(
            core = get(),
            images = get(),
        )
    }
    single { PickedStreams(core = get()) }
    single {
        UserMarks(
            core = get(),
            images = get(),
        )
    }
}
