package nzbcast.server.settings

import io.github.carterhudson.usenet.UsenetClient
import io.github.carterhudson.usenet.ktor.StreamRegistry
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.basicAuth
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.html.html
import kotlinx.html.stream.appendHTML
import kotlinx.serialization.json.Json
import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import nzbcast.server.HEADER_BOOT_ID
import nzbcast.server.Settings
import nzbcast.server.access.Access
import nzbcast.server.configureServer
import nzbcast.server.library.BlockUsageStore
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.LibraryChanges
import nzbcast.server.library.LibraryDatabase
import nzbcast.server.library.PlayabilityStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.logs.LogBuffer
import nzbcast.server.logs.LogLevel
import nzbcast.server.playback.BlockUsageTracker
import nzbcast.server.settings.form.SettingsValidator
import nzbcast.server.settings.page.MaintenanceState
import nzbcast.server.settings.page.SECRET_REENTER_PLACEHOLDER
import nzbcast.server.settings.page.SECRET_SET_PLACEHOLDER
import nzbcast.server.settings.page.SECRET_UNSET_PLACEHOLDER
import nzbcast.server.settings.page.settingsPage
import nzbcast.server.sources.testDatabase
import nzbcast.server.stats.ServerStatsSnapshot
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.playback.PlayTarget
import org.jetbrains.exposed.v1.jdbc.Database
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class SettingsPageTest {
    @Test
    fun `the page says a key or password is set without showing any of it`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\nTMDB_READ_TOKEN=token-wxyz\nUSENET_PASS=pass-qrst\n",
    ) { _ ->
        val page = client.get("/settings") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
        }.bodyAsText()
        assertTrue("placeholder=\"$SECRET_SET_PLACEHOLDER\"" in page)
        assertFalse("Set. Leave blank to keep it." in page)
        assertFalse("clear-toggle" in page)
        assertTrue("--ground: #101418;" in page)
        listOf("hunter2", "wxyz", "qrst").forEach { secret ->
            assertFalse(
                actual = secret in page,
                message = secret,
            )
        }
    }

    @Test
    fun `a saved key or password is dropped when its address changes, not when it stays`() {
        val saved = mapOf(
            "NEWZNAB_URL" to "https://indexer.example/api",
            "NEWZNAB_API_KEY" to "key",
            "NEWZNAB_ENABLED" to "true",
            "USENET_HOST" to "news.example.com",
            "USENET_PASS" to "pass",
            "USENET_BLOCK_1_HOST" to "block.example.com",
            "USENET_BLOCK_1_PASS" to "block-pass",
            "USENET_BLOCK_1_TLS" to "true",
            "USENET_BLOCK_1_ENABLED" to "true",
        )
        val unchanged = SettingsValidator.applySettingsForm(
            form = formParameters(
                listOf(
                    "NEWZNAB_SOURCE_SLOT" to "1",
                    "NEWZNAB_URL" to "https://indexer.example/api",
                    "NEWZNAB_API_KEY" to "",
                    "NEWZNAB_ENABLED" to "true",
                    "USENET_HOST" to "news.example.com",
                    "USENET_PASS" to "",
                    "USENET_BLOCK_1_SOURCE_SLOT" to "1",
                    "USENET_BLOCK_1_HOST" to "block.example.com",
                    "USENET_BLOCK_1_PASS" to "",
                    "USENET_BLOCK_1_TLS" to "true",
                    "USENET_BLOCK_1_ENABLED" to "true",
                ),
            ),
            saved = saved,
        )
        assertEquals(
            expected = saved,
            actual = unchanged,
        )

        val moved = SettingsValidator.applySettingsForm(
            form = formParameters(
                listOf(
                    "NEWZNAB_SOURCE_SLOT" to "1",
                    "NEWZNAB_URL" to "https://attacker.example/api",
                    "NEWZNAB_ENABLED" to "true",
                    "USENET_HOST" to "news.attacker.example",
                    "USENET_PASS" to "",
                    "USENET_BLOCK_1_SOURCE_SLOT" to "1",
                    "USENET_BLOCK_1_HOST" to "block.attacker.example",
                    "USENET_BLOCK_1_TLS" to "true",
                    "USENET_BLOCK_1_ENABLED" to "true",
                ),
            ),
            saved = saved,
        )
        assertEquals(
            expected = mapOf(
                "NEWZNAB_URL" to "https://attacker.example/api",
                "NEWZNAB_ENABLED" to "true",
                "USENET_HOST" to "news.attacker.example",
                "USENET_BLOCK_1_HOST" to "block.attacker.example",
                "USENET_BLOCK_1_TLS" to "true",
                "USENET_BLOCK_1_ENABLED" to "true",
            ),
            actual = moved,
        )
    }

    @Test
    fun `a new address keeps the key given with it`() {
        val values = SettingsValidator.applySettingsForm(
            form = formParameters(
                listOf(
                    "NEWZNAB_SOURCE_SLOT" to "1",
                    "NEWZNAB_URL" to "https://other.example/api",
                    "NEWZNAB_API_KEY" to "new-key",
                ),
            ),
            saved = mapOf(
                "NEWZNAB_URL" to "https://indexer.example/api",
                "NEWZNAB_API_KEY" to "key",
            ),
        )
        assertEquals(
            expected = "new-key",
            actual = values["NEWZNAB_API_KEY"],
        )
    }

    @Test
    fun `a failed indexer check hides the API key on the settings page`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\n" +
            "NEWZNAB_URL=https://indexer.example/api\n" +
            "NEWZNAB_API_KEY=secret-indexer-key\n",
        httpClient = HttpClient(
            MockEngine { request ->
                if (request.url.parameters["t"] == "caps") {
                    respond("""<caps><server title="Geek"/></caps>""")
                } else {
                    respondError(HttpStatusCode.InternalServerError)
                }
            },
        ) {
            expectSuccess = true
        },
    ) { _ ->
        val page = client.get("/settings") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
        }.bodyAsText()
        assertTrue("Indexer check failed:" in page)
        assertTrue("apikey=***" in page)
        assertFalse("secret-indexer-key" in page)
    }

    @Test
    fun `GET settings renders telemetry strip, jump rail, all 6 sections, indexers, block servers, and test buttons`() =
        testSettingsApplication(
            environmentContent = """
                NZBCAST_PASSWORD=hunter2
                TMDB_READ_TOKEN=tmdb-secret-111
                OMDB_API_KEY=omdb-secret-222
                NZBCAST_LANGUAGE=en
                NEWZNAB_NAME=MainGeek
                NEWZNAB_URL=https://one.example/api
                NEWZNAB_API_KEY=idx-secret-333
                NEWZNAB_TIMEOUT=25
                NEWZNAB_2_NAME=BackupSlug
                NEWZNAB_2_URL=https://two.example/api
                NEWZNAB_2_API_KEY=idx-secret-444
                NEWZNAB_2_ENABLED=false
                USENET_HOST=news.example.com
                USENET_PORT=119
                USENET_TLS=false
                USENET_PASS=usenet-secret-555
                USENET_BLOCK_1_HOST=block1.example.com
                USENET_BLOCK_1_PASS=block1-secret-666
                USENET_BLOCK_2_HOST=block2.example.com
                USENET_BLOCK_2_PASS=block2-secret-777
            """.trimIndent() + "\n",
            httpClient = HttpClient(
                MockEngine {
                    respond("""<caps><server title="Geek"/></caps>""")
                },
            ),
        ) { _ ->
            val page = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()

            listOf(
                "Catalog",
                "Playback",
                "Indexers",
                "Usenet Servers",
                "Access &amp; Network",
                "Maintenance",
                "telemetry-strip",
                "jump-rail",
                "href=\"#maintenance\"",
                "Instant",
                "sticky-save",
                "MainGeek",
                "BackupSlug",
                "https://one.example/api",
                "https://two.example/api",
                "block1.example.com",
                "block2.example.com",
                "CLEAR_OMDB_API_KEY",
                "CLEAR_USENET_PASS",
                "CLEAR_USENET_BLOCK_1_PASS",
                "CLEAR_USENET_BLOCK_2_PASS",
                "secret-clear-button",
                "data-clear-secret",
                "/settings/test/tmdb",
                "/settings/test/omdb",
                "/settings/test/indexer",
                "/settings/test/usenet",
                "/logs",
                "data-health-check=\"/health\"",
                "Release Ranking",
                "NZBCAST_MAX_QUALITY",
                "NZBCAST_HDR_PREFERENCE",
                "NZBCAST_REMUX_PREFERENCE",
                "NZBCAST_CODEC_PREFERENCE",
                "NZBCAST_MAX_SIZE_GB",
                "NZBCAST_MAX_AGE_DAYS",
                "NZBCAST_PREFERRED_GROUPS",
                "NZBCAST_BLOCKED_GROUPS",
                "NZBCAST_REGION",
                "NZBCAST_TRENDING_SOURCES",
                "NZBCAST_PREWARM_NEXT_EPISODE",
                "NZBCAST_PREFER_HEARING_IMPAIRED",
                "NZBCAST_CLAMP_RELEASE_GROUPS",
                "NZBCAST_PLAYABILITY_CHECK",
                "NZBCAST_EXTERNAL_SEGMENTS",
                "NZBCAST_FALLBACK_OUTRO",
                "NZBCAST_FAILURE_TTL_DAYS",
                "NZBCAST_WATCHED_PERCENT",
                "NZBCAST_PREWARM_PERCENT",
                "NZBCAST_PROBE_TIMEOUT_SECONDS",
                "NZBCAST_PARALLEL_ATTEMPTS",
                "NZBCAST_ANIME_LIBRARY",
                "NZBCAST_MATCH_ARTWORK_LANGUAGE",
                "NZBCAST_SERVER_NAME",
                "NZBCAST_LOG_REQUESTS",
                "data-reset-failed=\"/settings/reset-failed\"",
                "class=\"rail-group-label\"",
                "Configuration",
                "Live Operations",
                "class=\"settings-sidebar\"",
                "class=\"telemetry-card telemetry-card-row\"",
                "id=\"quick-reset-failed\"",
                "class=\"automation-grid\"",
                "class=\"checkbox-card\"",
                "Advanced tuning (5)",
            ).forEach { expected ->
                assertTrue(
                    actual = expected in page,
                    message = "Expected '$expected' in settings page",
                )
            }
            assertFalse(
                actual = "href=\"/health\"" in page,
                message = "Health should be an inline check button rather than a direct page link",
            )
            assertFalse(
                actual = "CLEAR_NEWZNAB_API_KEY" in page,
                message = "Required indexer API keys should not render a clear control",
            )
            assertFalse(
                actual = "CLEAR_NEWZNAB_2_API_KEY" in page,
                message = "Required indexer API keys should not render a clear control",
            )
            assertFalse(
                actual = "CLEAR_TMDB_READ_TOKEN" in page,
                message = "Required TMDB token should not render a clear control",
            )
            assertFalse(
                actual = "CLEAR_NZBCAST_PASSWORD" in page,
                message = "Server password should not render a clear control",
            )
            assertTrue(
                actual = page.indexOf("id=\"maintenance\"") > page.indexOf("</form>"),
                message = "Live Maintenance section should sit outside </form>",
            )
            assertFalse(
                actual = "data-initially-dirty=\"1\"" in page,
                message = "Clean configured settings page should not mark the save bar initially dirty",
            )

            listOf(
                "hunter2",
                "tmdb-secret-111",
                "omdb-secret-222",
                "idx-secret-333",
                "idx-secret-444",
                "usenet-secret-555",
                "block1-secret-666",
                "block2-secret-777",
            ).forEach { secret ->
                assertFalse(
                    actual = secret in page,
                    message = "Secret '$secret' leaked in HTML",
                )
            }
        }

    @Test
    fun `POST settings with invalid fields returns 400, preserves non-secret edits, and does not save or restart`() {
        val initialEnvironment = """
            NZBCAST_PASSWORD=hunter2
            TMDB_READ_TOKEN=saved-tmdb-secret
            NEWZNAB_URL=https://one.example/api
            NEWZNAB_API_KEY=saved-idx-secret
            USENET_HOST=news.example.com
        """.trimIndent() + "\n"
        var restarted = false

        testSettingsApplication(
            environmentContent = initialEnvironment,
            restart = { restarted = true },
        ) { environmentFile ->
            val response = client.submitForm(
                url = "/settings",
                formParameters = formParameters(
                    listOf(
                        "TMDB_READ_TOKEN" to "",
                        "NEWZNAB_SOURCE_SLOT" to "1",
                        "NEWZNAB_NAME" to "PrimaryEdited",
                        "NEWZNAB_URL" to "ftp://bad.example/api",
                        "NEWZNAB_API_KEY" to "",
                        "NEWZNAB_ENABLED" to "false",
                        "NEWZNAB_ENABLED" to "true",
                        "NEWZNAB_TIMEOUT" to "999",
                        "NEWZNAB_2_SOURCE_SLOT" to "",
                        "NEWZNAB_2_NAME" to "SecondRow",
                        "NEWZNAB_2_URL" to "https://valid2.example/api",
                        "NEWZNAB_2_API_KEY" to "typed-secret-never-echo",
                        "NEWZNAB_2_ENABLED" to "false",
                        "NEWZNAB_2_ENABLED" to "true",
                        "NEWZNAB_2_TIMEOUT" to "20",
                        "USENET_HOST" to "news.example.com:563",
                        "USENET_PORT" to "70000",
                        "USENET_TLS" to "false",
                        "USENET_TLS" to "true",
                        "USENET_CONNECTIONS" to "20",
                        "USENET_BLOCK_1_SOURCE_SLOT" to "",
                        "USENET_BLOCK_1_HOST" to "block.example.com",
                        "USENET_BLOCK_1_CONNECTIONS" to "0",
                        "NZBCAST_PASSWORD" to "new-pw-never-echo",
                        "NZBCAST_PASSWORD_CONFIRM" to "mismatch",
                    ),
                ),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }

            assertEquals(
                expected = HttpStatusCode.BadRequest,
                actual = response.status,
            )
            assertFalse(restarted)
            assertEquals(
                expected = initialEnvironment,
                actual = environmentFile.readText(),
            )

            val body = response.bodyAsText()
            val activeIndexersRail =
                "href=\"#indexers\" class=\"rail-link active\" data-rail-link=\"indexers\" aria-current=\"true\""
            assertTrue(activeIndexersRail in body)
            assertTrue("data-initially-dirty=\"1\"" in body)
            assertTrue("data-rail-error=\"indexers\">3</span>" in body)
            assertTrue("PrimaryEdited" in body)
            assertTrue("ftp://bad.example/api" in body)
            assertTrue("SecondRow" in body)
            assertTrue("https://valid2.example/api" in body)
            assertTrue("news.example.com:563" in body)
            assertTrue("70000" in body)
            assertTrue("block.example.com" in body)
            assertTrue("Enter a valid http:// or https:// URL." in body)
            assertTrue("Timeout must be between 3 and 120 seconds." in body)
            assertTrue("Enter a valid hostname or IP without a port or scheme." in body)
            assertTrue("Port must be a whole number from 1 to 65535." in body)
            assertTrue("Passwords do not match." in body)

            listOf(
                "saved-tmdb-secret",
                "saved-idx-secret",
                "typed-secret-never-echo",
                "new-pw-never-echo",
            ).forEach { secret ->
                assertFalse(
                    actual = secret in body,
                    message = "Secret '$secret' leaked in 400 page",
                )
            }
        }
    }

    @Test
    fun `POST settings with valid reordered indexers and block updates saves server env and restarts`() {
        var restarted = false
        testSettingsApplication(
            environmentContent = """
                NZBCAST_PASSWORD=hunter2
                TMDB_READ_TOKEN=saved-tmdb
                OMDB_API_KEY=saved-omdb
                NEWZNAB_URL=https://one.example/api
                NEWZNAB_API_KEY=key-one
                NEWZNAB_2_URL=https://two.example/api
                NEWZNAB_2_API_KEY=key-two
                USENET_HOST=news.example.com
                USENET_PASS=usenet-pass
                USENET_BLOCK_1_HOST=block1.example.com
                USENET_BLOCK_1_PASS=block1-pass
                USENET_BLOCK_2_HOST=block2.example.com
                USENET_BLOCK_2_PASS=block2-pass
            """.trimIndent() + "\n",
            restart = { restarted = true },
        ) { environmentFile ->
            val response = client.submitForm(
                url = "/settings",
                formParameters = formParameters(
                    listOf(
                        "TMDB_READ_TOKEN" to "",
                        "OMDB_API_KEY" to "",
                        "CLEAR_OMDB_API_KEY" to "true",
                        "NZBCAST_LANGUAGE" to "en",
                        "NZBCAST_SUBTITLE_LANGUAGE" to "",
                        "NZBCAST_SUBTITLES" to "",
                        "NZBCAST_MAX_QUALITY" to "2160p",
                        "NZBCAST_REGION" to "GB",
                        "NZBCAST_TRENDING_SOURCES" to "",
                        "NZBCAST_TRENDING_SOURCES" to "hulu",
                        "NZBCAST_TRENDING_SOURCES" to "netflix",
                        "NZBCAST_PREWARM_NEXT_EPISODE" to "false",
                        // Move old slot 2 to slot 1 (keeping its key), replace slot 2 with a brand new indexer
                        "NEWZNAB_SOURCE_SLOT" to "2",
                        "NEWZNAB_NAME" to "PromotedTwo",
                        "NEWZNAB_URL" to "https://two.example/api",
                        "NEWZNAB_API_KEY" to "",
                        "NEWZNAB_ENABLED" to "false",
                        "NEWZNAB_ENABLED" to "true",
                        "NEWZNAB_TIMEOUT" to "30",
                        "NEWZNAB_2_SOURCE_SLOT" to "",
                        "NEWZNAB_2_NAME" to "BrandNew",
                        "NEWZNAB_2_URL" to "https://three.example/api",
                        "NEWZNAB_2_API_KEY" to "key-three",
                        "NEWZNAB_2_ENABLED" to "false",
                        "NEWZNAB_2_ENABLED" to "true",
                        "NEWZNAB_2_TIMEOUT" to "15",
                        "USENET_HOST" to "news.example.com",
                        "USENET_PORT" to "563",
                        "USENET_TLS" to "false",
                        "USENET_TLS" to "true",
                        "USENET_USER" to "",
                        "USENET_PASS" to "",
                        "USENET_CONNECTIONS" to "20",
                        // Keep old block 2 as slot 1, clear its password, switch to port 119 plain
                        "USENET_BLOCK_1_SOURCE_SLOT" to "2",
                        "USENET_BLOCK_1_HOST" to "block2.example.com",
                        "USENET_BLOCK_1_PORT" to "119",
                        "USENET_BLOCK_1_TLS" to "false",
                        "USENET_BLOCK_1_USER" to "blkuser",
                        "USENET_BLOCK_1_PASS" to "",
                        "CLEAR_USENET_BLOCK_1_PASS" to "true",
                        "USENET_BLOCK_1_CONNECTIONS" to "8",
                        "USENET_BLOCK_1_ENABLED" to "false",
                        "USENET_BLOCK_1_ENABLED" to "true",
                        "NZBCAST_PASSWORD" to "",
                        "NZBCAST_PASSWORD_CONFIRM" to "",
                        "NZBCAST_HOSTNAMES" to "box.local",
                    ),
                ),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }

            val bootId = client.get("/health").headers[HEADER_BOOT_ID]
            assertTrue(!bootId.isNullOrBlank())

            assertEquals(
                expected = HttpStatusCode.Found,
                actual = response.status,
            )
            assertEquals(
                expected = settingsSavedRoute(bootId),
                actual = response.headers[HttpHeaders.Location],
            )
            assertTrue(restarted)

            val persisted = readEnvironment(environmentFile)
            assertNull(persisted["OMDB_API_KEY"])
            assertEquals(
                expected = "PromotedTwo",
                actual = persisted["NEWZNAB_NAME"],
            )
            assertEquals(
                expected = "https://two.example/api",
                actual = persisted["NEWZNAB_URL"],
            )
            assertEquals(
                expected = "key-two",
                actual = persisted["NEWZNAB_API_KEY"],
            )
            assertEquals(
                expected = "30",
                actual = persisted["NEWZNAB_TIMEOUT"],
            )
            assertEquals(
                expected = "BrandNew",
                actual = persisted["NEWZNAB_2_NAME"],
            )
            assertEquals(
                expected = "https://three.example/api",
                actual = persisted["NEWZNAB_2_URL"],
            )
            assertEquals(
                expected = "key-three",
                actual = persisted["NEWZNAB_2_API_KEY"],
            )
            assertEquals(
                expected = "block2.example.com",
                actual = persisted["USENET_BLOCK_1_HOST"],
            )
            assertEquals(
                expected = "119",
                actual = persisted["USENET_BLOCK_1_PORT"],
            )
            assertEquals(
                expected = "false",
                actual = persisted["USENET_BLOCK_1_TLS"],
            )
            assertNull(persisted["USENET_BLOCK_1_PASS"])
            assertNull(persisted["USENET_BLOCK_2_HOST"])
            assertNull(persisted["USENET_BLOCK_2_PASS"])
            assertEquals(
                expected = "box.local",
                actual = persisted["NZBCAST_HOSTNAMES"],
            )
            assertEquals(
                expected = "2160p",
                actual = persisted["NZBCAST_MAX_QUALITY"],
            )
            assertEquals(
                expected = "GB",
                actual = persisted["NZBCAST_REGION"],
            )
            assertEquals(
                expected = "netflix,hulu",
                actual = persisted["NZBCAST_TRENDING_SOURCES"],
            )
            assertEquals(
                expected = "false",
                actual = persisted["NZBCAST_PREWARM_NEXT_EPISODE"],
            )

            val savedPage = client.get(settingsSavedRoute(bootId)) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("Saved. The server is restarting" in savedPage)
            assertTrue("Restarting" in savedPage)
            assertFalse("Setup needed" in savedPage)
        }
    }

    @Test
    fun `POST settings rejects cross-origin requests with 403`() {
        val initialEnvironment = "NZBCAST_PASSWORD=hunter2\nTMDB_READ_TOKEN=saved-tmdb\n"
        var restarted = false
        testSettingsApplication(
            environmentContent = initialEnvironment,
            restart = { restarted = true },
        ) { environmentFile ->
            val response = client.submitForm(
                url = "/settings",
                formParameters = formParameters(
                    listOf("TMDB_READ_TOKEN" to "x"),
                ),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://attacker.example",
                )
            }
            assertEquals(
                expected = HttpStatusCode.Forbidden,
                actual = response.status,
            )
            assertFalse(restarted)
            assertEquals(
                expected = initialEnvironment,
                actual = environmentFile.readText(),
            )
        }
    }

    @Test
    fun `GET settings skips probing the primary indexer when NEWZNAB_ENABLED is false`() {
        var requests = 0
        testSettingsApplication(
            environmentContent = """
                NZBCAST_PASSWORD=hunter2
                NEWZNAB_URL=https://disabled.example/api
                NEWZNAB_API_KEY=disabled-secret
                NEWZNAB_ENABLED=false
            """.trimIndent() + "\n",
            httpClient = HttpClient(
                MockEngine {
                    requests += 1
                    respondError(HttpStatusCode.InternalServerError)
                },
            ),
        ) { _ ->
            val response = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }
            assertEquals(
                expected = HttpStatusCode.OK,
                actual = response.status,
            )
            assertEquals(
                expected = 0,
                actual = requests,
            )
            val page = response.bodyAsText()
            assertFalse("Indexer check failed:" in page)
            assertFalse("Connected to" in page)
            assertFalse("disabled-secret" in page)
        }
    }

    @Test
    fun `POST settings reset-failed requires auth and same-origin and clears failure stores`() {
        val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
        val failed = FailedReleaseStore(database)
        val unavailable = UnavailableStore(database)
        val playability = PlayabilityStore(database)
        val libraryChanges = LibraryChanges()

        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
            failedReleases = failed,
            unavailable = unavailable,
            playability = playability,
            libraryChanges = libraryChanges,
        ) { _ ->
            failed.markFailed("dead-guid")
            unavailable.mark(PlayTarget.Movie(tmdbId = 12))
            playability.record(
                type = MediaType.MOVIE,
                tmdbId = 99,
                plays = false,
            )

            val initialPage = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("1 failed release, 1 unavailable title, 1 hidden title" in initialPage)

            val unauthenticated = client.post("/settings/reset-failed") {
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            assertEquals(HttpStatusCode.Unauthorized, unauthenticated.status)

            val crossOrigin = client.post("/settings/reset-failed") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://attacker.example",
                )
            }
            assertEquals(HttpStatusCode.Forbidden, crossOrigin.status)
            assertEquals(1L, failed.count())
            assertEquals(1L, unavailable.count())
            assertEquals(1L, playability.countHidden())

            coroutineScope {
                val changeReceived = async(start = CoroutineStart.UNDISPATCHED) {
                    libraryChanges.events.first()
                }
                val cleared = client.post("/settings/reset-failed") {
                    basicAuth(
                        username = "me",
                        password = "hunter2",
                    )
                    header(
                        key = HttpHeaders.Host,
                        value = "localhost",
                    )
                    header(
                        key = HttpHeaders.Origin,
                        value = "http://localhost",
                    )
                }
                assertEquals(HttpStatusCode.OK, cleared.status)
                assertEquals(0L, failed.count())
                assertEquals(0L, unavailable.count())
                assertEquals(0L, playability.countHidden())
                withTimeout(1.seconds) { changeReceived.await() }
            }
        }
    }

    @Test
    fun `POST settings release-groups clear removes single or all locks`() {
        val database = LibraryDatabase.open(createTempDirectory().resolve("library.db"))
        val releaseGroups = SeriesReleaseGroupStore(database)

        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
            releaseGroups = releaseGroups,
        ) { _ ->
            releaseGroups.remember(
                tmdbId = 101,
                releaseGroup = "GroupA",
                seriesName = "Sample Show One",
            )
            releaseGroups.remember(
                tmdbId = 202,
                releaseGroup = "GroupB",
                seriesName = "Sample Show Two",
            )

            val page = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("Sample Show One: GroupA" in page)
            assertTrue("Sample Show Two: GroupB" in page)
            assertTrue("data-clear-release-groups=\"/settings/release-groups/clear?tmdbId=101\"" in page)
            assertTrue("aria-label=\"Clear release group lock for Sample Show One\"" in page)
            assertFalse("TMDB #101" in page)

            val crossOrigin = client.post("/settings/release-groups/clear?tmdbId=101") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://attacker.example",
                )
            }
            assertEquals(HttpStatusCode.Forbidden, crossOrigin.status)

            val invalid = client.post("/settings/release-groups/clear?tmdbId=abc") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            assertEquals(HttpStatusCode.BadRequest, invalid.status)

            val clearOne = client.post("/settings/release-groups/clear?tmdbId=101") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            assertEquals(HttpStatusCode.NoContent, clearOne.status)
            assertEquals(listOf(202), releaseGroups.listAll().map { it.tmdbId })

            val clearAll = client.post("/settings/release-groups/clear") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            assertEquals(HttpStatusCode.NoContent, clearAll.status)
            assertEquals(emptyList(), releaseGroups.listAll())
        }
    }

    @Test
    fun `GET settings backup downloads a readable SQLite snapshot`() {
        val dbDir = createTempDirectory()
        val database = LibraryDatabase.open(dbDir.resolve("library.db"))
        val releaseGroups = SeriesReleaseGroupStore(database)

        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
            database = database,
            releaseGroups = releaseGroups,
        ) { _ ->
            releaseGroups.remember(
                tmdbId = 55,
                releaseGroup = "GroupBackup",
            )

            val unauthenticated = client.get("/settings/backup")
            assertEquals(HttpStatusCode.Unauthorized, unauthenticated.status)

            val response = client.get("/settings/backup") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }
            assertEquals(HttpStatusCode.OK, response.status)
            val disposition = response.headers[HttpHeaders.ContentDisposition].orEmpty()
            assertTrue("nzbcast-library.db" in disposition)

            val downloaded = createTempDirectory().resolve("downloaded.db")
            downloaded.writeBytes(response.bodyAsBytes())
            val restored = LibraryDatabase.open(downloaded)
            assertEquals(
                expected = "GroupBackup",
                actual = SeriesReleaseGroupStore(restored).groupFor(tmdbId = 55),
            )
        }
    }

    @Test
    fun `GET settings notes when release group clamping is off`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\nNZBCAST_CLAMP_RELEASE_GROUPS=false\n",
    ) { _ ->
        val page = client.get("/settings") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
        }.bodyAsText()

        assertTrue("Not in use while 'Keep series on the same release group' is off." in page)
    }

    @Test
    fun `GET settings checks all enabled indexers in parallel and shows block usage and directories`() {
        val checkedHosts = ConcurrentLinkedQueue<String>()
        val mockHttp = HttpClient(
            MockEngine { request ->
                checkedHosts += request.url.host
                val title = when (request.url.host) {
                    "one.example" -> "Indexer One"
                    "two.example" -> "Indexer Two"
                    else -> "Unexpected"
                }
                respond(
                    content = "<caps><server title=\"$title\"/></caps>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = ContentType.Application.Xml.toString(),
                    ),
                )
            },
        )

        testSettingsApplication(
            environmentContent = """
                NZBCAST_PASSWORD=hunter2
                NEWZNAB_URL=https://one.example/api
                NEWZNAB_API_KEY=key-1
                NEWZNAB_2_URL=https://two.example/api
                NEWZNAB_2_API_KEY=key-2
                NEWZNAB_3_URL=https://disabled.example/api
                NEWZNAB_3_API_KEY=key-3
                NEWZNAB_3_ENABLED=false
                USENET_HOST=news.example.com
                USENET_BLOCK_1_HOST=block1.example.com
                USENET_BLOCK_1_ENABLED=false
                USENET_BLOCK_2_HOST=block2.example.com
            """.trimIndent() + "\n",
            httpClient = mockHttp,
            wireUsenetClient = true,
        ) { environmentFile ->
            val page = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()

            assertTrue("Connected to Indexer One. The key works." in page)
            assertTrue("Connected to Indexer Two. The key works." in page)
            assertFalse("disabled.example" in checkedHosts)
            val block1Index = page.indexOf("block1.example.com")
            val block2Index = page.indexOf("block2.example.com")
            val firstUsageIndex = page.indexOf("Used: 0 B (0 articles)")
            val secondUsageIndex = page.indexOf(
                string = "Used: 0 B (0 articles)",
                startIndex = firstUsageIndex + 1,
            )
            assertTrue(block1Index in 0 until block2Index)
            assertTrue(firstUsageIndex > block1Index)
            assertTrue(secondUsageIndex > block2Index)
            assertTrue("Config directory: ${environmentFile.toAbsolutePath().normalize().parent}" in page)
            assertTrue("Data directory:" in page)

            val callsAfterFirstLoad = checkedHosts.size
            val cachedPage = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("Connected to Indexer One. The key works." in cachedPage)
            assertEquals(callsAfterFirstLoad, checkedHosts.size)

            val bootId = client.get("/health").headers[HEADER_BOOT_ID]
            assertTrue(!bootId.isNullOrBlank())
            val savedPage = client.get(settingsSavedRoute(bootId)) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertFalse("Used: 0 B (0 articles)" in savedPage)
        }
    }

    @Test
    fun `block usage displays quota cap status and reset endpoint clears persisted usage`() {
        val blockUsageStore = BlockUsageStore(testDatabase())
        runBlocking {
            blockUsageStore.add(
                accountKey = "block1.example.com:563:",
                host = "block1.example.com",
                articlesDelta = 2_000L,
                bytesDelta = 1_500_000_000L,
            )
        }

        testSettingsApplication(
            environmentContent = BLOCK_QUOTA_ENV,
            blockUsageStore = blockUsageStore,
            wireUsenetClient = true,
        ) { _ ->
            val before = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("Used: 1.50 GB / 1 GB (2000 articles)" in before)
            assertTrue("Quota reached" in before)
            assertTrue("1 block at quota" in before)

            val resetResponse = postBlockUsageReset(slot = "1")
            assertEquals(
                expected = HttpStatusCode.OK,
                actual = resetResponse.status,
            )
            val resetBody = resetResponse.bodyAsText()
            assertTrue("Used: 0 B / 1 GB (0 articles)" in resetBody)
            assertTrue("\"anyQuotaReached\":false" in resetBody)

            val after = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("Used: 0 B / 1 GB (0 articles)" in after)
            assertFalse("Quota reached" in after)
        }
    }

    @Test
    fun `block usage reset refuses cross-site requests`() = testSettingsApplication(
        environmentContent = BLOCK_QUOTA_ENV,
        wireUsenetClient = true,
    ) { _ ->
        val response = postBlockUsageReset(
            slot = "1",
            origin = "http://evil.example",
        )
        assertEquals(
            expected = HttpStatusCode.Forbidden,
            actual = response.status,
        )
    }

    @Test
    fun `block usage reset returns 400 for an invalid slot`() = testSettingsApplication(
        environmentContent = BLOCK_QUOTA_ENV,
        wireUsenetClient = true,
    ) { _ ->
        val response = postBlockUsageReset(slot = "abc")
        assertEquals(
            expected = HttpStatusCode.BadRequest,
            actual = response.status,
        )
    }

    @Test
    fun `block usage reset returns 404 for an unknown slot`() = testSettingsApplication(
        environmentContent = BLOCK_QUOTA_ENV,
        wireUsenetClient = true,
    ) { _ ->
        val response = postBlockUsageReset(slot = "99")
        assertEquals(
            expected = HttpStatusCode.NotFound,
            actual = response.status,
        )
    }

    private suspend fun ApplicationTestBuilder.postBlockUsageReset(
        slot: String,
        origin: String = "http://localhost",
    ) = client.post("/settings/block-usage/reset?slot=$slot") {
        basicAuth(
            username = "me",
            password = "hunter2",
        )
        header(
            key = HttpHeaders.Host,
            value = "localhost",
        )
        header(
            key = HttpHeaders.Origin,
            value = origin,
        )
    }

    @Test
    fun `invalid POST removing block 1 does not attach block 1 usage to a newly added block`() =
        testSettingsApplication(
            environmentContent = """
                NZBCAST_PASSWORD=hunter2
                TMDB_READ_TOKEN=tmdb-secret
                NEWZNAB_URL=https://indexer.example/api
                NEWZNAB_API_KEY=idx-secret
                USENET_HOST=news.example.com
                USENET_BLOCK_1_HOST=block1.example.com
            """.trimIndent() + "\n",
            wireUsenetClient = true,
        ) { _ ->
            val response = client.submitForm(
                url = "/settings",
                formParameters = formParameters(
                    listOf(
                        "TMDB_READ_TOKEN" to "",
                        "NEWZNAB_SOURCE_SLOT" to "1",
                        "NEWZNAB_URL" to "https://indexer.example/api",
                        "NEWZNAB_API_KEY" to "",
                        "NEWZNAB_ENABLED" to "true",
                        "USENET_HOST" to "news.example.com",
                        "USENET_BLOCK_1_SOURCE_SLOT" to "",
                        "USENET_BLOCK_1_HOST" to "brand-new-block.example.com",
                        "USENET_BLOCK_1_ENABLED" to "true",
                        "NZBCAST_PROBE_TIMEOUT_SECONDS" to "10",
                    ),
                ),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            val body = response.bodyAsText()
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("brand-new-block.example.com" in body)
            assertFalse("""class="block-usage"""" in body)
        }

    @Test
    fun `POST settings with invalid advanced tuning returns 400 and expands the Advanced details section`() =
        testSettingsApplication(
            environmentContent = """
                NZBCAST_PASSWORD=hunter2
                TMDB_READ_TOKEN=tmdb-secret
                NEWZNAB_URL=https://indexer.example/api
                NEWZNAB_API_KEY=idx-secret
                USENET_HOST=news.example.com
            """.trimIndent() + "\n",
        ) { _ ->
            val response = client.submitForm(
                url = "/settings",
                formParameters = formParameters(
                    listOf(
                        "TMDB_READ_TOKEN" to "",
                        "NEWZNAB_SOURCE_SLOT" to "1",
                        "NEWZNAB_URL" to "https://indexer.example/api",
                        "NEWZNAB_API_KEY" to "",
                        "NEWZNAB_ENABLED" to "true",
                        "USENET_HOST" to "news.example.com",
                        "NZBCAST_PROBE_TIMEOUT_SECONDS" to "10",
                    ),
                ),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            val body = response.bodyAsText()
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue(
                actual = Regex(
                    """<details class="sub-group" open="open">\s*<summary>\s*""" +
                        """<h3>Advanced tuning \(\d+\)</h3>\s*</summary>""",
                ).containsMatchIn(body),
                message = "Expected Advanced tuning sub-group to be expanded on tuning validation error",
            )
            assertTrue("Probe timeout must be a whole number from 30 to 300." in body)
        }

    @Test
    fun `telemetry quick clear button is disabled when nothing is marked and enabled when items are marked`() {
        val database = testDatabase()
        val failedReleases = FailedReleaseStore(database)

        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
            failedReleases = failedReleases,
        ) { _ ->
            val disabledQuickClear = Regex("""<button[^>]*id="quick-reset-failed"[^>]*disabled="disabled"""")
            val emptyPage = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue(
                actual = disabledQuickClear.containsMatchIn(emptyPage),
                message = "Expected quick clear button to be disabled when no items are marked",
            )

            failedReleases.markFailed("dead-release")

            val markedPage = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("id=\"quick-reset-failed\"" in markedPage)
            assertFalse(
                actual = disabledQuickClear.containsMatchIn(markedPage),
                message = "Expected quick clear button to be enabled when items are marked",
            )
        }
    }

    @Test
    fun `settings page integrates live logs section and jump-rail entry`() {
        val logBuffer = LogBuffer()
        logBuffer.add("Server ready")
        logBuffer.add(
            text = "Connection reset",
            level = LogLevel.ERROR,
        )
        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
            logs = logBuffer,
        ) { _ ->
            val page = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("""href="#logs" class="rail-link" data-rail-link="logs"""" in page)
            assertTrue("""<span class="rail-badge">Live</span>""" in page)
            assertTrue("""<section class="settings-card" id="logs">""" in page)
            assertTrue("Live Logs" in page)
            assertTrue("""id="stream-badge"""" in page)
            assertTrue("""id="log-panel"""" in page)
            assertTrue("""href="/logs" class="button-secondary button-link">Full screen</a>""" in page)
            assertTrue("Server ready" in page)
            assertTrue("""class="log-row is-error" data-level="ERROR"""" in page)

            val invalidPost = client.submitForm(
                url = "/settings",
                formParameters = formParameters(listOf("NZBCAST_PROBE_TIMEOUT_SECONDS" to "999")),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            assertEquals(HttpStatusCode.BadRequest, invalidPost.status)
            val invalidBody = invalidPost.bodyAsText()
            assertTrue("""href="#logs" class="rail-link" data-rail-link="logs"""" in invalidBody)
            assertTrue("""<section class="settings-card" id="logs">""" in invalidBody)
        }
    }

    @Test
    fun `settings page shows the stats card and serves its numbers only when signed in`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\n",
    ) { _ ->
        val page = client.get("/settings") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
        }.bodyAsText()
        assertTrue("""href="#stats" class="rail-link" data-rail-link="stats"""" in page)
        assertTrue("""<section class="settings-card" id="stats">""" in page)
        assertTrue("""data-stats-url="/settings/stats"""" in page)
        assertTrue("""id="stats-chart"""" in page)
        val libraryIndex = page.indexOf("var uPlot=")
        val firstUseIndex = page.indexOf("new uPlot(")
        assertTrue(
            actual = libraryIndex in 0..<firstUseIndex,
            message = "Expected the chart library to load before the stats script",
        )
        assertEquals(
            expected = 1,
            actual = "Live Operations".toRegex().findAll(page).count(),
        )

        val stats = client.get("/settings/stats") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
        }
        assertEquals(
            expected = HttpStatusCode.OK,
            actual = stats.status,
        )
        val snapshot = Json.decodeFromString<ServerStatsSnapshot>(stats.bodyAsText())
        assertEquals(
            expected = 0L,
            actual = snapshot.playback.openedCount,
        )
        assertEquals(
            expected = 120,
            actual = snapshot.activity.usenetBytesPerSecond.size,
        )
        assertEquals(
            expected = 120,
            actual = snapshot.activity.streamBytesPerSecond.size,
        )

        assertEquals(
            expected = HttpStatusCode.Unauthorized,
            actual = client.get("/settings/stats").status,
        )
    }

    @Test
    fun `renders a phone QR code card for a LAN host in the settings sidebar`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\n",
    ) { _ ->
        val page = client.get("/settings") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
            header(
                key = HttpHeaders.Host,
                value = "192.168.1.42:8700",
            )
        }.bodyAsText()
        assertTrue("""class="telemetry-card qr-card"""" in page)
        assertTrue("Open on phone" in page)
        assertTrue("""<div class="qr-url">http://192.168.1.42:8700/settings</div>""" in page)
        assertTrue("""role="img" aria-label="QR code for http://192.168.1.42:8700/settings"""" in page)
    }

    @Test
    fun `renders a phone QR code card for a bracketed IPv6 host without a port`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\n",
    ) { _ ->
        val page = client.get("/settings") {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
            header(
                key = HttpHeaders.Host,
                value = "[fd00::10]",
            )
        }.bodyAsText()
        assertTrue("""<div class="qr-url">http://[fd00::10]/settings</div>""" in page)
    }

    @Test
    fun `keeps the phone QR code card when re-rendering invalid settings`() = testSettingsApplication(
        environmentContent = "NZBCAST_PASSWORD=hunter2\n",
    ) { _ ->
        val invalidPost = client.submitForm(
            url = "/settings",
            formParameters = formParameters(listOf("NZBCAST_PROBE_TIMEOUT_SECONDS" to "999")),
        ) {
            basicAuth(
                username = "me",
                password = "hunter2",
            )
            header(
                key = HttpHeaders.Host,
                value = "192.168.1.42:8700",
            )
            header(
                key = HttpHeaders.Origin,
                value = "http://192.168.1.42:8700",
            )
        }
        assertEquals(HttpStatusCode.BadRequest, invalidPost.status)
        val invalidBody = invalidPost.bodyAsText()
        assertTrue("""<div class="qr-url">http://192.168.1.42:8700/settings</div>""" in invalidBody)
    }

    @Test
    fun `omits the phone QR code card when no reachable URL is provided`() {
        val html = buildString {
            appendHTML().html {
                settingsPage(
                    savedValues = emptyMap(),
                    submittedForm = null,
                    indexers = emptyList(),
                    blocks = emptyList(),
                    validation = null,
                    savedBanner = false,
                    indexerStatuses = emptyMap(),
                    blockUsage = emptyMap(),
                    missing = emptyList(),
                    hasPassword = true,
                    configDir = "/config",
                    dataDir = "/data",
                    maintenance = MaintenanceState(
                        failedReleaseCount = 0L,
                        unavailableTitleCount = 0L,
                        hiddenPlayabilityCount = 0L,
                        releaseGroups = emptyList(),
                        clampReleaseGroups = true,
                        canDownloadBackup = false,
                        failureTtlDays = 7,
                    ),
                    logs = null,
                    phoneSettingsUrl = null,
                )
            }
        }
        assertFalse("""class="telemetry-card qr-card"""" in html)
    }

    @Test
    fun `saved banner exposes matching boot id and stale saved param redirects to clean settings`() =
        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
        ) { _ ->
            val bootId = client.get("/health").headers[HEADER_BOOT_ID]
            assertTrue(!bootId.isNullOrBlank())

            val normalPage = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertFalse("data-boot-id=" in normalPage)

            val savedPage = client.get(settingsSavedRoute(bootId)) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            assertTrue("data-boot-id=\"$bootId\"" in savedPage)
            assertTrue("\"bootIdHeader\":\"$HEADER_BOOT_ID\"" in savedPage)

            val noFollowClient = createClient { followRedirects = false }
            val staleResponse = noFollowClient.get(settingsSavedRoute("old-boot-id")) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }
            assertEquals(
                expected = HttpStatusCode.Found,
                actual = staleResponse.status,
            )
            assertEquals(
                expected = ROUTE_SETTINGS,
                actual = staleResponse.headers[HttpHeaders.Location],
            )
        }

    @Test
    fun `optional secret clear state and re-enter placeholder render accurately on validation error`() =
        testSettingsApplication(
            environmentContent = listOf(
                "NZBCAST_PASSWORD=hunter2",
                "TMDB_READ_TOKEN=token-1",
                "OMDB_API_KEY=omdb-secret",
                "NEWZNAB_URL=https://indexer.example/api",
                "NEWZNAB_API_KEY=indexer-secret",
                "USENET_HOST=news.example.com",
                "USENET_PASS=usenet-secret",
                "USENET_BLOCK_1_HOST=block.example.com",
                "USENET_BLOCK_1_PASS=block-secret",
                "USENET_BLOCK_1_ENABLED=true",
            ).joinToString("\n") + "\n",
        ) { _ ->
            val initialPage = client.get("/settings") {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
            }.bodyAsText()
            val initialOmdbMarkup = markupBetween(
                page = initialPage,
                startMarker = "id=\"OMDB_API_KEY\"",
                endMarker = "id=\"test-omdb\"",
            )
            assertTrue("placeholder=\"$SECRET_SET_PLACEHOLDER\"" in initialOmdbMarkup)
            assertTrue("name=\"CLEAR_OMDB_API_KEY\"" in initialOmdbMarkup)
            assertTrue("value=\"false\"" in initialOmdbMarkup)
            assertTrue("data-clear-secret=\"OMDB_API_KEY\"" in initialOmdbMarkup)
            assertFalse("hidden=\"\"" in initialOmdbMarkup)

            val invalidResponse = client.submitForm(
                url = "/settings",
                formParameters = formParameters(
                    listOf(
                        "OMDB_API_KEY" to "",
                        "CLEAR_OMDB_API_KEY" to "true",
                        "NEWZNAB_SOURCE_SLOT" to "1",
                        "NEWZNAB_URL" to "not-a-url",
                        "NEWZNAB_API_KEY" to "",
                        "NEWZNAB_ENABLED" to "true",
                        "USENET_HOST" to "news.example.com",
                        "USENET_PASS" to "newly-typed-pass",
                        "CLEAR_USENET_PASS" to "false",
                        "USENET_BLOCK_1_SOURCE_SLOT" to "1",
                        "USENET_BLOCK_1_HOST" to "block.example.com",
                        "USENET_BLOCK_1_PASS" to "",
                        "CLEAR_USENET_BLOCK_1_PASS" to "true",
                        "USENET_BLOCK_1_ENABLED" to "true",
                    ),
                ),
            ) {
                basicAuth(
                    username = "me",
                    password = "hunter2",
                )
                header(
                    key = HttpHeaders.Host,
                    value = "localhost",
                )
                header(
                    key = HttpHeaders.Origin,
                    value = "http://localhost",
                )
            }
            assertEquals(
                expected = HttpStatusCode.BadRequest,
                actual = invalidResponse.status,
            )

            val rerendered = invalidResponse.bodyAsText()
            assertFalse("newly-typed-pass" in rerendered)

            val omdbMarkup = markupBetween(
                page = rerendered,
                startMarker = "id=\"OMDB_API_KEY\"",
                endMarker = "id=\"test-omdb\"",
            )
            assertTrue("placeholder=\"$SECRET_UNSET_PLACEHOLDER\"" in omdbMarkup)
            assertTrue("name=\"CLEAR_OMDB_API_KEY\"" in omdbMarkup)
            assertTrue("value=\"true\"" in omdbMarkup)
            assertTrue("hidden=\"\"" in omdbMarkup)

            val usenetPassMarkup = markupBetween(
                page = rerendered,
                startMarker = "id=\"USENET_PASS\"",
                endMarker = "id=\"USENET_CONNECTIONS\"",
            )
            assertTrue("placeholder=\"$SECRET_REENTER_PLACEHOLDER\"" in usenetPassMarkup)

            val blockPassMarkup = markupBetween(
                page = rerendered,
                startMarker = "id=\"USENET_BLOCK_1_PASS\"",
                endMarker = "id=\"USENET_BLOCK_1_CONNECTIONS\"",
            )
            assertTrue("placeholder=\"$SECRET_UNSET_PLACEHOLDER\"" in blockPassMarkup)
            assertTrue("name=\"CLEAR_USENET_BLOCK_1_PASS\"" in blockPassMarkup)
            assertTrue("value=\"true\"" in blockPassMarkup)
            assertTrue("hidden=\"\"" in blockPassMarkup)
        }

    private fun markupBetween(
        page: String,
        startMarker: String,
        endMarker: String,
    ): String {
        val start = page.indexOf(startMarker)
        val end = page.indexOf(
            string = endMarker,
            startIndex = start,
        )
        return page.substring(
            startIndex = start,
            endIndex = end,
        )
    }

    @Test
    fun `POST settings track-selections clear removes single or all remembered tracks`() {
        val trackSelections = SeriesTrackSelectionStore(testDatabase())

        testSettingsApplication(
            environmentContent = "NZBCAST_PASSWORD=hunter2\n",
            trackSelections = trackSelections,
        ) { environmentFile ->
            trackSelections.rememberAudio(
                tmdbId = 101,
                audioLanguage = "eng",
                seriesName = "Sample Show One",
            )
            trackSelections.rememberSubtitle(
                tmdbId = 101,
                subtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.FORCED,
                ),
            )
            trackSelections.rememberSubtitle(
                tmdbId = 202,
                subtitle = SubtitleSelection.Off,
                seriesName = "Sample Show Two",
            )

            val page = fetchSettingsPage()
            assertTrue("Sample Show One: Audio eng, Subtitles eng (forced)" in page)
            assertTrue("Sample Show Two: Subtitles off" in page)
            assertTrue("data-clear-track-selections=\"/settings/track-selections/clear?tmdbId=101\"" in page)
            assertFalse(TRACK_MEMORY_OFF_NOTE in page)

            assertEquals(
                expected = HttpStatusCode.Forbidden,
                actual = clearTracks(
                    query = "?tmdbId=101",
                    origin = "http://attacker.example",
                ),
            )
            assertEquals(
                expected = HttpStatusCode.BadRequest,
                actual = clearTracks(query = "?tmdbId=abc"),
            )
            assertEquals(2, trackSelections.listAll().size)

            assertEquals(
                expected = HttpStatusCode.NoContent,
                actual = clearTracks(query = "?tmdbId=101"),
            )
            assertEquals(listOf(202), trackSelections.listAll().map { it.tmdbId })

            assertEquals(
                expected = HttpStatusCode.NoContent,
                actual = clearTracks(),
            )
            assertEquals(emptyList(), trackSelections.listAll())

            // A client turns both flags off, which rewrites server.env without a restart.
            environmentFile.writeText(
                "NZBCAST_PASSWORD=hunter2\n" +
                    "NZBCAST_REMEMBER_AUDIO_SELECTIONS=false\n" +
                    "NZBCAST_REMEMBER_SUBTITLE_SELECTIONS=false\n",
            )
            assertTrue(TRACK_MEMORY_OFF_NOTE in fetchSettingsPage())
        }
    }

    private suspend fun ApplicationTestBuilder.fetchSettingsPage(): String = client.get("/settings") {
        basicAuth(
            username = "me",
            password = "hunter2",
        )
    }.bodyAsText()

    private suspend fun ApplicationTestBuilder.clearTracks(
        query: String = "",
        origin: String = "http://localhost",
    ): HttpStatusCode = client.post("/settings/track-selections/clear$query") {
        basicAuth(
            username = "me",
            password = "hunter2",
        )
        header(
            key = HttpHeaders.Host,
            value = "localhost",
        )
        header(
            key = HttpHeaders.Origin,
            value = origin,
        )
    }.status

    private fun testSettingsApplication(
        environmentContent: String,
        httpClient: HttpClient = HttpClient(MockEngine { respondError(HttpStatusCode.NotFound) }),
        failedReleases: FailedReleaseStore? = null,
        unavailable: UnavailableStore? = null,
        playability: PlayabilityStore? = null,
        libraryChanges: LibraryChanges? = null,
        releaseGroups: SeriesReleaseGroupStore? = null,
        trackSelections: SeriesTrackSelectionStore? = null,
        database: Database? = null,
        logs: LogBuffer? = null,
        blockUsageStore: BlockUsageStore? = null,
        wireUsenetClient: Boolean = false,
        restart: () -> Unit = {},
        block: suspend ApplicationTestBuilder.(environmentFile: Path) -> Unit,
    ) = testApplication {
        val config = createTempDirectory()
        val configDir = config.resolve("nzbcast").createDirectories()
        val environmentFile = configDir.resolve("server.env")
        environmentFile.writeText(environmentContent)
        val settings = Settings.fromEnvironment(
            mapOf(
                "HOME" to "/nonexistent",
                "NZBCAST_CONFIG_DIR" to configDir.toString(),
                "NZBCAST_PASSWORD" to "hunter2",
            ),
        )
        val resolvedBlockUsageStore = blockUsageStore ?: if (wireUsenetClient) {
            BlockUsageStore(LibraryDatabase.open(config.resolve("library.db")))
        } else {
            null
        }
        val usenetClient = if (wireUsenetClient) {
            UsenetClient(
                server = settings.usenet,
                fallbacks = settings.usenetBlocks.map { it.server },
            )
        } else {
            null
        }
        val blockUsageTracker = if (resolvedBlockUsageStore != null && usenetClient != null) {
            BlockUsageTracker(
                blocks = settings.usenetBlocks,
                store = resolvedBlockUsageStore,
                liveArticles = usenetClient::articlesFromFallbacks,
                liveBytes = usenetClient::bytesFromFallbacks,
            )
        } else {
            null
        }
        try {
            application {
                configureServer(
                    dependencies = org.koin.dsl.module {
                        single { httpClient }
                        if (failedReleases != null) single { failedReleases }
                        if (unavailable != null) single { unavailable }
                        if (playability != null) single { playability }
                        if (libraryChanges != null) single { libraryChanges }
                        if (releaseGroups != null) single { releaseGroups }
                        if (trackSelections != null) single { trackSelections }
                        if (database != null) single { database }
                        if (logs != null) single { logs }
                        if (resolvedBlockUsageStore != null) single { resolvedBlockUsageStore }
                        if (blockUsageTracker != null) single { blockUsageTracker }
                        if (usenetClient != null) {
                            single { usenetClient }
                            single { StreamRegistry() }
                        }
                    },
                    settings = settings,
                    access = Access(
                        password = settings.password,
                        secret = ByteArray(32),
                    ),
                    restart = restart,
                )
            }
            block(environmentFile)
        } finally {
            usenetClient?.close()
        }
    }

    private fun formParameters(entries: List<Pair<String, String>>): Parameters = parameters {
        entries.forEach { [name, value] ->
            append(
                name = name,
                value = value,
            )
        }
    }
}

private const val TRACK_MEMORY_OFF_NOTE = "Not in use while both track memory toggles are off."
private const val BLOCK_QUOTA_ENV =
    "NZBCAST_PASSWORD=hunter2\n" +
        "TMDB_READ_TOKEN=tmdb-secret\n" +
        "NEWZNAB_URL=https://indexer.example/api\n" +
        "NEWZNAB_API_KEY=idx-secret\n" +
        "USENET_HOST=news.example.com\n" +
        "USENET_BLOCK_1_HOST=block1.example.com\n" +
        "USENET_BLOCK_1_QUOTA_GB=1\n"
