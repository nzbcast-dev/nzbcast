package nzbcast.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import nzbcast.api.Outcome
import nzbcast.server.catalog.ConnectionCheckOk
import nzbcast.server.catalog.omdb.OmdbClient
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.LibraryDatabase
import nzbcast.server.library.OmdbRatingsStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.playback.segments.SegmentLookupService
import nzbcast.server.settings.IndexerStatusCache
import nzbcast.server.settings.KEY_NZBCAST_INDEXER_GRAB_USER_AGENT
import nzbcast.server.settings.KEY_NZBCAST_INDEXER_QUERY_USER_AGENT
import nzbcast.server.settings.KEY_NZBCAST_METADATA_USER_AGENT
import nzbcast.server.settings.KEY_NZBCAST_SEGMENTS_USER_AGENT
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.KEY_USENET_HOST
import nzbcast.server.settings.MAX_USER_AGENT_LENGTH
import nzbcast.server.settings.SUFFIX_API_KEY
import nzbcast.server.settings.SUFFIX_GRAB_USER_AGENT
import nzbcast.server.settings.SUFFIX_QUERY_USER_AGENT
import nzbcast.server.settings.SUFFIX_SOURCE_SLOT
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.form.SettingsValidator
import nzbcast.server.settings.indexerKey
import nzbcast.server.settings.testing.IndexerTestRequest
import nzbcast.server.settings.testing.OmdbTestRequest
import nzbcast.server.settings.testing.TmdbTestRequest
import nzbcast.server.settings.testing.handleIndexerTest
import nzbcast.server.settings.testing.handleOmdbTest
import nzbcast.server.settings.testing.handleTmdbTest
import nzbcast.server.sources.IndexerStatus
import nzbcast.server.sources.NewznabClient
import nzbcast.server.sources.SourceService
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class UserAgentSettingsTest {
    @Test
    fun `Settings defaults to conventional User-Agent values and supports global and per-indexer overrides`() {
        val defaults = Settings.fromEnvironment(
            processEnvironment = mapOf("HOME" to "/nonexistent"),
        )
        assertEquals(UserAgentSettings.DEFAULT, defaults.userAgents)
        for (value in listOf(
            defaults.userAgents.indexerQuery,
            defaults.userAgents.indexerGrab,
            defaults.userAgents.metadata,
            defaults.userAgents.segments,
        )) {
            assertFalse(
                value.contains(
                    other = "nzbcast",
                    ignoreCase = true,
                ),
            )
        }

        val custom = Settings.fromEnvironment(
            processEnvironment = mapOf(
                "HOME" to "/nonexistent",
                KEY_NZBCAST_INDEXER_QUERY_USER_AGENT to "CustomQuery/1.0",
                KEY_NZBCAST_INDEXER_GRAB_USER_AGENT to "CustomGrab/2.0",
                KEY_NZBCAST_METADATA_USER_AGENT to "CustomMeta/3.0",
                KEY_NZBCAST_SEGMENTS_USER_AGENT to "CustomSegments/4.0",
                urlKey(1) to "https://one.example/api",
                apiKeyKey(1) to "key-1",
                queryUserAgentKey(1) to "SlotOneQuery/1.0",
                grabUserAgentKey(1) to "SlotOneGrab/1.0",
                urlKey(2) to "https://two.example/api",
                apiKeyKey(2) to "key-2",
            ),
        )
        assertEquals("CustomQuery/1.0", custom.userAgents.indexerQuery)
        assertEquals("CustomGrab/2.0", custom.userAgents.indexerGrab)
        assertEquals("CustomMeta/3.0", custom.userAgents.metadata)
        assertEquals("CustomSegments/4.0", custom.userAgents.segments)
        assertEquals("SlotOneQuery/1.0", custom.indexers[0].queryUserAgent)
        assertEquals("SlotOneGrab/1.0", custom.indexers[0].grabUserAgent)
        assertNull(custom.indexers[1].queryUserAgent)
        assertNull(custom.indexers[1].grabUserAgent)
        assertEquals("SlotOneQuery/1.0", custom.userAgents.indexerQueryFor(custom.indexers[0].queryUserAgent))
        assertEquals("CustomQuery/1.0", custom.userAgents.indexerQueryFor(custom.indexers[1].queryUserAgent))
        assertEquals("SlotOneGrab/1.0", custom.userAgents.indexerGrabFor(custom.indexers[0].grabUserAgent))
        assertEquals("CustomGrab/2.0", custom.userAgents.indexerGrabFor(custom.indexers[1].grabUserAgent))
    }

    @Test
    fun `Settings falls back to defaults when environment User-Agent is non-ASCII, has control chars, or is too long`() {
        val invalid = Settings.fromEnvironment(
            processEnvironment = mapOf(
                "HOME" to "/nonexistent",
                KEY_NZBCAST_INDEXER_QUERY_USER_AGENT to "Bad\nAgent",
                KEY_NZBCAST_INDEXER_GRAB_USER_AGENT to "Smart\u201cQuote/1.0",
                KEY_NZBCAST_METADATA_USER_AGENT to "x".repeat(MAX_USER_AGENT_LENGTH + 1),
            ),
        )
        assertEquals(UserAgentSettings.DEFAULT_INDEXER_QUERY, invalid.userAgents.indexerQuery)
        assertEquals(UserAgentSettings.DEFAULT_INDEXER_GRAB, invalid.userAgents.indexerGrab)
        assertEquals(UserAgentSettings.DEFAULT_BROWSER, invalid.userAgents.metadata)
    }

    @Test
    fun `NewznabClient sends query User-Agent for searches and status and grab User-Agent for nzb downloads`() =
        runTest {
            val [http, seen] = recordingClient(contentType = ContentType.Application.Xml) { request ->
                when {
                    request.url.encodedPath.endsWith("/getnzb") -> "<nzb/>"
                    request.url.parameters["t"] == "caps" -> """<caps><server title="TestIndexer"/></caps>"""
                    else -> "<rss><channel/></rss>"
                }
            }

            val client = NewznabClient(
                http = http,
                baseUrl = "https://indexer.example/api",
                apiKey = "secret",
                queryUserAgent = "QueryAgent/1.0",
                grabUserAgent = "GrabAgent/2.0",
            )

            assertIs<IndexerStatus.Working>(client.status())
            client.text("sample")
            client.nzb("https://indexer.example/getnzb?id=1")

            assertEquals(
                listOf<String?>("QueryAgent/1.0", "QueryAgent/1.0", "QueryAgent/1.0", "GrabAgent/2.0"),
                seen.map { it.second },
            )
        }

    @Test
    fun `TmdbClient and OmdbClient send configured User-Agent on API and verify calls`() = runTest {
        val seen = mutableListOf<String?>()
        val engine = MockEngine { request ->
            seen += request.headers[HttpHeaders.UserAgent]
            val body = when {
                request.url.host.contains("themoviedb") && request.url.encodedPath.endsWith("/authentication") ->
                    """{"success":true}"""
                request.url.host.contains("themoviedb") ->
                    """{"genres":[]}"""
                else ->
                    """{"Response":"True","imdbRating":"8.0","Ratings":[]}"""
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    name = HttpHeaders.ContentType,
                    value = ContentType.Application.Json.toString(),
                ),
            )
        }
        val sharedHttp = HttpClient(engine) { install(HttpTimeout) }

        val tmdb = TmdbClient(
            http = TmdbClient.httpClient(
                readToken = "tok",
                engine = engine,
                userAgent = "MetaAgent/1.0",
            ),
        )
        tmdb.movieGenres()
        assertIs<ConnectionCheckOk>(
            TmdbClient.verify(
                http = sharedHttp,
                readToken = "tok",
                userAgent = "MetaVerify/1.0",
            ),
        )

        val database = LibraryDatabase.open(createTempDirectory().resolve("lib.db"))
        val omdb = OmdbClient(
            apiKey = "key",
            http = sharedHttp,
            store = OmdbRatingsStore(database),
            userAgent = "OmdbAgent/1.0",
        )
        omdb.ratings("tt1234567")
        assertIs<ConnectionCheckOk>(
            OmdbClient.verify(
                apiKey = "key",
                http = sharedHttp,
                userAgent = "OmdbVerify/1.0",
            ),
        )

        assertEquals(
            listOf<String?>("MetaAgent/1.0", "MetaVerify/1.0", "OmdbAgent/1.0", "OmdbVerify/1.0"),
            seen,
        )
    }

    @Test
    fun `SegmentLookupService forwards configured User-Agent to IntroDB, AniSkip, and AnimeIdIndex`() = runTest {
        val [http, seen] = recordingClient(contentType = ContentType.Application.Json) { request ->
            when (request.url.host) {
                "api.introdb.app" -> "{}"
                "raw.githubusercontent.com" ->
                    """[{"mal_id":100,"themoviedb_id":42,"type":"TV","season":{"tmdb":1}}]"""
                "api.aniskip.com" -> """{"found":false,"results":[]}"""
                else -> "{}"
            }
        }

        val service = SegmentLookupService(
            titleInfo = {
                SegmentLookupService.TitleInfo(
                    anime = true,
                    imdbId = "tt1234567",
                )
            },
            http = http,
            userAgent = "SegmentsAgent/1.0",
        )

        service.segments(
            episode = PlayTarget.Episode(
                tmdbId = 42,
                season = 1,
                episode = 1,
            ),
            durationSeconds = 1440.0,
        )

        assertTrue(seen.isNotEmpty())
        assertTrue(seen.all { it.second == "SegmentsAgent/1.0" })
        assertEquals(
            setOf("api.introdb.app", "raw.githubusercontent.com", "api.aniskip.com"),
            seen.map { it.first }.toSet(),
        )
    }

    @Test
    fun `SettingsValidator validates and persists global and per-indexer User-Agent fields`() {
        val baseSaved = mapOf(
            KEY_TMDB_READ_TOKEN to "tmdb-tok",
            KEY_USENET_HOST to "news.example",
            urlKey(1) to "https://one.example/api",
            apiKeyKey(1) to "key-1",
            KEY_NZBCAST_METADATA_USER_AGENT to "OldMeta/1.0",
        )

        val validForm = Parameters.build {
            append(KEY_NZBCAST_INDEXER_QUERY_USER_AGENT, "QueryAgent/1.0")
            append(KEY_NZBCAST_INDEXER_GRAB_USER_AGENT, "GrabAgent/1.0")
            append(KEY_NZBCAST_METADATA_USER_AGENT, "")
            append(KEY_NZBCAST_SEGMENTS_USER_AGENT, "SegmentsAgent/1.0")
            append(urlKey(1), "https://one.example/api")
            append(queryUserAgentKey(1), "SlotQuery/1.0")
            append(grabUserAgentKey(1), "SlotGrab/1.0")
            append(KEY_USENET_HOST, "news.example")
        }

        val validation = SettingsValidator.validate(
            form = validForm,
            saved = baseSaved,
        )
        assertTrue(validation.isValid)

        val applied = SettingsValidator.applySettingsForm(
            form = validForm,
            saved = baseSaved,
        )
        assertEquals("QueryAgent/1.0", applied[KEY_NZBCAST_INDEXER_QUERY_USER_AGENT])
        assertEquals("GrabAgent/1.0", applied[KEY_NZBCAST_INDEXER_GRAB_USER_AGENT])
        assertNull(applied[KEY_NZBCAST_METADATA_USER_AGENT])
        assertEquals("SegmentsAgent/1.0", applied[KEY_NZBCAST_SEGMENTS_USER_AGENT])
        assertEquals("SlotQuery/1.0", applied[queryUserAgentKey(1)])
        assertEquals("SlotGrab/1.0", applied[grabUserAgentKey(1)])

        val invalidForm = Parameters.build {
            append(KEY_NZBCAST_INDEXER_QUERY_USER_AGENT, "Bad\nHeader")
            append(KEY_NZBCAST_METADATA_USER_AGENT, "a".repeat(MAX_USER_AGENT_LENGTH + 1))
            append(urlKey(1), "https://one.example/api")
            append(queryUserAgentKey(1), "Bad\u0007Char")
            append(KEY_USENET_HOST, "news.example")
        }
        val invalidResult = SettingsValidator.validate(
            form = invalidForm,
            saved = baseSaved,
        )
        assertFalse(invalidResult.isValid)
        assertTrue(invalidResult.errorsForField(KEY_NZBCAST_INDEXER_QUERY_USER_AGENT).isNotEmpty())
        assertTrue(invalidResult.errorsForField(KEY_NZBCAST_METADATA_USER_AGENT).isNotEmpty())
        assertTrue(invalidResult.errorsForField(queryUserAgentKey(1)).isNotEmpty())
    }

    @Test
    fun `connection test handlers honor typed, cleared, and saved User-Agent values`() = runTest {
        val [http, seen] = recordingClient(contentType = ContentType.Application.Json) { request ->
            when {
                request.url.host.contains("themoviedb") -> """{"success":true}"""
                request.url.host.contains("omdbapi") -> """{"Response":"True"}"""
                request.url.parameters["t"] == "caps" -> """<caps><server title="Idx"/></caps>"""
                else -> "<rss><channel/></rss>"
            }
        }
        val saved = mapOf(
            KEY_TMDB_READ_TOKEN to "tok",
            KEY_OMDB_API_KEY to "key",
            KEY_NZBCAST_METADATA_USER_AGENT to "SavedMeta/1.0",
            KEY_NZBCAST_INDEXER_QUERY_USER_AGENT to "SavedQuery/1.0",
            urlKey(1) to "https://one.example/api",
            apiKeyKey(1) to "key-1",
            queryUserAgentKey(1) to "SavedSlotQuery/1.0",
        )

        handleTmdbTest(
            request = TmdbTestRequest(
                useSaved = true,
                userAgent = "TypedMeta/1.0",
            ),
            saved = saved,
            http = http,
        )
        handleOmdbTest(
            request = OmdbTestRequest(
                useSaved = true,
                userAgent = "",
            ),
            saved = saved,
            http = http,
        )
        handleIndexerTest(
            request = IndexerTestRequest(
                url = "https://one.example/api",
                savedSlot = 1,
                queryUserAgent = null,
            ),
            saved = saved,
            http = http,
        )
        handleIndexerTest(
            request = IndexerTestRequest(
                url = "https://one.example/api",
                savedSlot = 1,
                queryUserAgent = "",
            ),
            saved = saved,
            http = http,
        )

        assertEquals(
            listOf<String?>(
                "TypedMeta/1.0",
                UserAgentSettings.DEFAULT_BROWSER,
                "SavedSlotQuery/1.0",
                "SavedSlotQuery/1.0",
                UserAgentSettings.DEFAULT_INDEXER_QUERY,
                UserAgentSettings.DEFAULT_INDEXER_QUERY,
            ),
            seen.map { it.second },
        )
    }

    @Test
    fun `IndexerStatusCache keys cache entries by queryUserAgent`() = runTest {
        val [http, seen] = recordingClient(contentType = ContentType.Application.Xml) { request ->
            if (request.url.parameters["t"] == "caps") {
                """<caps><server title="${request.headers[HttpHeaders.UserAgent]}"/></caps>"""
            } else {
                "<rss><channel/></rss>"
            }
        }
        val cache = IndexerStatusCache(http = lazyOf(http))

        val [first, second] = withContext(Dispatchers.Default) {
            cache.status(
                url = "https://one.example/api",
                apiKey = "key",
                timeout = 5.seconds,
                queryUserAgent = "AgentA/1.0",
            ) to cache.status(
                url = "https://one.example/api",
                apiKey = "key",
                timeout = 5.seconds,
                queryUserAgent = "AgentB/1.0",
            )
        }

        assertEquals(IndexerStatus.Working("AgentA/1.0"), first)
        assertEquals(IndexerStatus.Working("AgentB/1.0"), second)
        assertEquals(4, seen.size)
    }

    @Test
    fun `SourceService grabs NZB with the originating indexer's grab User-Agent`() = runTest {
        var grabbedUserAgent: String? = null
        val engine = MockEngine { request ->
            val body = when {
                request.url.host.contains("themoviedb") -> """
                    {
                        "id": 1,
                        "title": "Sample Movie",
                        "release_date": "2020-01-01",
                        "external_ids": { "imdb_id": "tt1234567" }
                    }
                """.trimIndent()
                request.url.host == "one.example" ->
                    "<rss><channel/></rss>"
                request.url.host == "two.example" && request.url.encodedPath.endsWith("/getnzb") -> {
                    grabbedUserAgent = request.headers[HttpHeaders.UserAgent]
                    "<nzb/>"
                }
                else -> """
                    <rss><channel><item>
                        <guid>guid-2</guid>
                        <title>Sample.Movie.2020.1080p.WEB-DL.H264-GroupA</title>
                        <link>https://two.example/getnzb?id=2</link>
                        <enclosure length="1000000000" type="application/x-nzb"/>
                    </item></channel></rss>
                """.trimIndent()
            }
            val contentType = if (request.url.host.contains("themoviedb")) {
                ContentType.Application.Json
            } else {
                ContentType.Application.Xml
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    name = HttpHeaders.ContentType,
                    value = contentType.toString(),
                ),
            )
        }
        val http = HttpClient(engine) { install(HttpTimeout) }
        val tmdb = TmdbClient(
            http = TmdbClient.httpClient(
                readToken = "tok",
                engine = engine,
            ),
        )
        val database = LibraryDatabase.open(createTempDirectory().resolve("two-indexer.db"))
        val service = SourceService(
            tmdb = tmdb,
            indexers = listOf(
                NewznabClient(
                    http = http,
                    baseUrl = "https://one.example/api",
                    apiKey = "key-1",
                    queryUserAgent = "OneQuery/1.0",
                    grabUserAgent = "OneGrab/1.0",
                ),
                NewznabClient(
                    http = http,
                    baseUrl = "https://two.example/api",
                    apiKey = "key-2",
                    queryUserAgent = "TwoQuery/1.0",
                    grabUserAgent = "TwoGrab/2.0",
                ),
            ),
            failedReleases = FailedReleaseStore(database),
            language = { null },
            seriesReleaseGroups = SeriesReleaseGroupStore(database),
        )

        val sources = assertIs<Outcome.Ok<List<Source>>>(
            service.sources(PlayTarget.Movie(1)),
        ).value
        val item = requireNotNull(service.item(sources.single().id))
        service.nzb(item)

        assertEquals("TwoGrab/2.0", grabbedUserAgent)
    }

    @Test
    fun `applySettingsForm compacts per-indexer User-Agent keys and removes stale slots`() {
        val saved = mapOf(
            KEY_TMDB_READ_TOKEN to "tmdb-tok",
            KEY_USENET_HOST to "news.example",
            urlKey(1) to "https://one.example/api",
            apiKeyKey(1) to "key-1",
            queryUserAgentKey(1) to "OneQuery/1.0",
            urlKey(3) to "https://three.example/api",
            apiKeyKey(3) to "key-3",
            queryUserAgentKey(3) to "ThreeQuery/1.0",
            grabUserAgentKey(3) to "ThreeGrab/1.0",
        )
        val form = Parameters.build {
            append(sourceSlotKey(1), "1")
            append(urlKey(1), "https://one.example/api")
            append(queryUserAgentKey(1), "OneQuery/1.0")
            append(sourceSlotKey(3), "3")
            append(urlKey(3), "https://three.example/api")
            append(queryUserAgentKey(3), "ThreeQuery/1.0")
            append(grabUserAgentKey(3), "ThreeGrab/1.0")
            append(KEY_USENET_HOST, "news.example")
        }

        val applied = SettingsValidator.applySettingsForm(
            form = form,
            saved = saved,
        )

        assertEquals("OneQuery/1.0", applied[queryUserAgentKey(1)])
        assertEquals("ThreeQuery/1.0", applied[queryUserAgentKey(2)])
        assertEquals("ThreeGrab/1.0", applied[grabUserAgentKey(2)])
        assertNull(applied[queryUserAgentKey(3)])
        assertNull(applied[grabUserAgentKey(3)])
    }

    private fun recordingClient(
        contentType: ContentType,
        bodyFor: (HttpRequestData) -> String,
    ): Pair<HttpClient, MutableList<Pair<String, String?>>> {
        val seen = mutableListOf<Pair<String, String?>>()
        val client = HttpClient(
            MockEngine { request ->
                seen += request.url.host to request.headers[HttpHeaders.UserAgent]
                respond(
                    content = bodyFor(request),
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        name = HttpHeaders.ContentType,
                        value = contentType.toString(),
                    ),
                )
            },
        ) {
            install(HttpTimeout)
        }
        return client to seen
    }

    private fun urlKey(slot: Int): String = indexerKey(
        slot = slot,
        suffix = SUFFIX_URL,
    )

    private fun apiKeyKey(slot: Int): String = indexerKey(
        slot = slot,
        suffix = SUFFIX_API_KEY,
    )

    private fun sourceSlotKey(slot: Int): String = indexerKey(
        slot = slot,
        suffix = SUFFIX_SOURCE_SLOT,
    )

    private fun queryUserAgentKey(slot: Int): String = indexerKey(
        slot = slot,
        suffix = SUFFIX_QUERY_USER_AGENT,
    )

    private fun grabUserAgentKey(slot: Int): String = indexerKey(
        slot = slot,
        suffix = SUFFIX_GRAB_USER_AGENT,
    )
}
