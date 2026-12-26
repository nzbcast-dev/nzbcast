package nzbcast.server.library

import nzbcast.server.Settings
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun libraryModule(settings: Settings): Module = module {
    // Saving settings rewrites server.env and restarts the server; failures from before then get another try.
    val forgetBefore = settings.environmentFile.toFile().lastModified()

    single { LibraryDatabase.open(settings.libraryFile) }
    single { ProgressStore(get()) }
    single { MyListStore(get()) }
    single { SeriesReleaseGroupStore(get()) }
    single {
        FailedReleaseStore(
            database = get(),
            forgetBefore = forgetBefore,
        )
    }
    single {
        UnavailableStore(
            database = get(),
            forgetBefore = forgetBefore,
        )
    }
    single {
        PlayabilityStore(
            database = get(),
            forgetBefore = forgetBefore,
        )
    }
}
