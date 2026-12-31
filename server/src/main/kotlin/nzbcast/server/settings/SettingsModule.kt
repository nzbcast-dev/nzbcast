package nzbcast.server.settings

import io.ktor.client.HttpClient
import nzbcast.server.access.Access
import nzbcast.server.Settings
import nzbcast.server.logs.LogRoutes
import nzbcast.server.logs.RequestTraceToggle
import nzbcast.server.settings.page.SignInRoutes
import nzbcast.server.settings.testing.NntpProbe
import nzbcast.server.settings.testing.SettingsTestRoutes
import nzbcast.server.settings.testing.UsenetNntpProbe
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun settingsRoutesModule(
    settings: Settings,
    access: Access,
    bootId: String,
    restart: () -> Unit,
): Module = module {
    single { IndexerStatusCache(http = lazy { get<HttpClient>() }) }
    single {
        PasswordSetupRoutes(
            environmentFile = settings.environmentFile,
            restart = restart,
        )
    }
    single { SignInRoutes(access = access) }
    single {
        SettingsRoutes(
            settings = settings,
            bootId = bootId,
            failedReleases = getOrNull(),
            unavailable = getOrNull(),
            playability = getOrNull(),
            libraryChanges = getOrNull(),
            releaseGroups = getOrNull(),
            trackSelections = getOrNull(),
            database = getOrNull(),
            logs = getOrNull(),
            requestTrace = getOrNull(),
            blockUsageTracker = getOrNull(),
            blockUsageStore = getOrNull(),
            indexerStatusCache = get(),
            statsRoutes = get(),
            restart = restart,
        )
    }
    single {
        SettingsTestRoutes(
            settings = settings,
            http = lazy { get<HttpClient>() },
            nntpProbe = lazy { getOrNull<NntpProbe>() ?: UsenetNntpProbe() },
        )
    }
    single { RequestTraceToggle(initial = settings.logRequests) }
    single {
        LogRoutes(
            logs = get(),
            requestTrace = get(),
        )
    }
}
