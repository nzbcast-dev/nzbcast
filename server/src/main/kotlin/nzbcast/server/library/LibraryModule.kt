package nzbcast.server.library

import nzbcast.server.Settings
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun libraryModule(settings: Settings): Module = module {
    // Saving settings rewrites server.env and restarts the server; failures from before then get another try.
    val forgetBefore = settings.environmentFile.toFile().lastModified()

    single { LibraryDatabase.open(settings.libraryFile) }
    single {
        ProgressStore(
            database = get(),
            watchedFraction = settings.tuning.watchedFraction,
        )
    }
    single { MyListStore(get()) }
    single { SeriesReleaseGroupStore(get()) }
    single { SeriesTrackSelectionStore(get()) }
    single { DisplayPreferencesStore(get()) }
    single { OmdbRatingsStore(get()) }
    single { BlockUsageStore(get()) }
    single {
        FailedReleaseStore(
            database = get(),
            forgetBefore = forgetBefore,
            maxAgeMillis = settings.tuning.failureTtlMillis,
        )
    }
    single {
        UnavailableStore(
            database = get(),
            forgetBefore = forgetBefore,
            maxAgeMillis = settings.tuning.failureTtlMillis,
        )
    }
    single {
        PlayabilityStore(
            database = get(),
            forgetBefore = forgetBefore,
        )
    }
}
