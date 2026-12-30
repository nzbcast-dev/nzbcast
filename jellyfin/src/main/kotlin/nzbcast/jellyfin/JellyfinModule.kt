package nzbcast.jellyfin

import nzbcast.jellyfin.browse.browseModule
import nzbcast.jellyfin.client.ClientCapabilitiesStore
import nzbcast.jellyfin.client.ClientRoutes
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.playback.PlaybackCoordinator
import nzbcast.jellyfin.playback.PlaybackRoutes
import nzbcast.jellyfin.playback.PlaybackSessions
import nzbcast.jellyfin.system.SocketRoutes
import nzbcast.jellyfin.system.SystemRoutes
import nzbcast.jellyfin.userdata.UserDataRoutes
import nzbcast.jellyfin.userdata.UserMarks
import org.koin.core.module.Module
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

/** Koin module for the Jellyfin frontend; expects [nzbcast.api.NzbCore] and Ktor [io.ktor.client.HttpClient]. */
val jellyfinModule: Module = module {
    includes(browseModule)

    singleOf(::ItemImages)
    singleOf(::ClientCapabilitiesStore)
    single { PlaybackSessions(core = get()) }
    singleOf(::PlaybackCoordinator)
    singleOf(::UserMarks)

    singleOf(::SystemRoutes)
    singleOf(::ClientRoutes)
    singleOf(::SocketRoutes)
    singleOf(::UserDataRoutes)
    singleOf(::PlaybackRoutes)
    singleOf(::JellyfinRoutes)
}
