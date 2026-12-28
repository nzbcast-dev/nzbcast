package nzbcast.jellyfin

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import nzbcast.api.NzbCore
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertNotNull

class JellyfinModuleTest {
    @Test
    fun `jellyfinModule resolves JellyfinRoutes and all playback dependencies`() {
        val http = HttpClient(MockEngine { respondOk() })
        try {
            val koin = koinApplication {
                modules(
                    module {
                        single<NzbCore> { FakeCore() }
                        single { http }
                    },
                    jellyfinModule,
                )
            }.koin

            assertNotNull(koin.get<JellyfinRoutes>())
        } finally {
            http.close()
        }
    }
}
