package nzbcast.server.settings

import io.ktor.client.HttpClient
import nzbcast.server.access.Access
import nzbcast.server.Settings
import nzbcast.server.logs.LogRoutes
import nzbcast.server.settings.page.SignInRoutes
import nzbcast.server.settings.testing.NntpProbe
import nzbcast.server.settings.testing.SettingsTestRoutes
import nzbcast.server.settings.testing.SocketNntpProbe
import org.koin.core.module.Module
import org.koin.dsl.module

internal fun settingsRoutesModule(
    settings: Settings,
    access: Access,
    restart: () -> Unit,
): Module = module {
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
            http = lazy { get<HttpClient>() },
            failedReleases = getOrNull(),
            unavailable = getOrNull(),
            restart = restart,
        )
    }
    single {
        SettingsTestRoutes(
            settings = settings,
            http = lazy { get<HttpClient>() },
            nntpProbe = lazy { getOrNull<NntpProbe>() ?: SocketNntpProbe() },
        )
    }
    single { LogRoutes(logs = get()) }
}
