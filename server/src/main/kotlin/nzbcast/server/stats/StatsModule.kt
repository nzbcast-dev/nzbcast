package nzbcast.server.stats

import nzbcast.server.Settings
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun statsModule(settings: Settings): Module = module {
    single { StatsCollector() }
    single {
        StatsRoutes(
            settings = settings,
            collector = get(),
            usenet = getOrNull(),
            blockUsageTracker = getOrNull(),
            blockUsageStore = getOrNull(),
            indexerStatusCache = get(),
            failedReleases = getOrNull(),
            unavailable = getOrNull(),
            playability = getOrNull(),
            releaseGroups = getOrNull(),
            trackSelections = getOrNull(),
            myList = getOrNull(),
            progress = getOrNull(),
        )
    }
}
