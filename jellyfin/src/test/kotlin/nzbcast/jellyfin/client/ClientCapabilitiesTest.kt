package nzbcast.jellyfin.client

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.browse.BrowseCatalog
import nzbcast.jellyfin.browse.LibraryRoutes
import nzbcast.jellyfin.browse.TitleLists
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.playback.PlaybackCoordinator
import nzbcast.jellyfin.playback.PlaybackRoutes
import nzbcast.jellyfin.playback.PlaybackSessions
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import nzbcast.shared.playback.VideoCodec
import kotlin.test.Test
import kotlin.test.assertEquals

class ClientCapabilitiesTest {

    @Test
    fun `DeviceProfileDto distinguishes restricted, unrestricted wildcard, and unstated video codecs`() {
        val restricted = DeviceProfileDto(
            maxStreamingBitrate = 20_000_000L,
            directPlayProfiles = listOf(
                DirectPlayProfileDto(type = "Audio", videoCodec = "h264"),
                DirectPlayProfileDto(type = "Video", videoCodec = "h264, h265, vp9"),
                DirectPlayProfileDto(type = "Video", videoCodec = "AVC, HEVC"),
            ),
        ).toClientCapabilities()

        assertEquals(
            expected = ClientCapabilities(
                maxBitrateBps = 20_000_000L,
                supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC),
            ),
            actual = restricted,
        )

        val wildcard = DeviceProfileDto(
            maxStreamingBitrate = 40_000_000L,
            directPlayProfiles = listOf(
                DirectPlayProfileDto(type = "Video", videoCodec = "h264"),
                DirectPlayProfileDto(type = "Video", videoCodec = "*"),
            ),
        ).toClientCapabilities()

        assertEquals(
            expected = ClientCapabilities(
                maxBitrateBps = 40_000_000L,
                supportedVideoCodecs = emptySet(),
            ),
            actual = wildcard,
        )

        val unmappedOnly = DeviceProfileDto(
            maxStreamingBitrate = 0L,
            directPlayProfiles = listOf(
                DirectPlayProfileDto(type = "Video", videoCodec = "vp9"),
            ),
        ).toClientCapabilities()

        assertEquals(
            expected = ClientCapabilities.NONE,
            actual = unmappedOnly,
        )

        val missingProfiles = DeviceProfileDto(
            maxStreamingBitrate = 15_000_000L,
            directPlayProfiles = null,
        ).toClientCapabilities()

        assertEquals(
            expected = ClientCapabilities(
                maxBitrateBps = 15_000_000L,
                supportedVideoCodecs = null,
            ),
            actual = missingProfiles,
        )
    }

    @Test
    fun `ClientCapabilitiesStore isolates devices and lets wildcard profiles clear cached restrictions`() {
        val store = ClientCapabilitiesStore()
        store.record(
            clientKey = "device-phone",
            capabilities = ClientCapabilities(
                maxBitrateBps = 40_000_000L,
                supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC),
            ),
        )
        store.record(
            clientKey = "device-tv",
            capabilities = ClientCapabilities(
                maxBitrateBps = 120_000_000L,
                supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC, VideoCodec.AV1),
            ),
        )

        assertEquals(
            expected = ClientCapabilities(
                maxBitrateBps = 8_000_000L,
                supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC),
            ),
            actual = store.resolve(
                clientKey = "device-phone",
                override = ClientCapabilities(maxBitrateBps = 8_000_000L),
            ),
        )

        // Wildcard override (emptySet) clears the cached codec restriction instead of inheriting it.
        assertEquals(
            expected = ClientCapabilities(
                maxBitrateBps = 40_000_000L,
                supportedVideoCodecs = emptySet(),
            ),
            actual = store.resolve(
                clientKey = "device-phone",
                override = ClientCapabilities(supportedVideoCodecs = emptySet()),
            ),
        )

        // Recording NONE clears a stale cached profile, without affecting other devices.
        store.record(
            clientKey = "device-phone",
            capabilities = ClientCapabilities.NONE,
        )
        assertEquals(
            expected = ClientCapabilities.NONE,
            actual = store.resolve(clientKey = "device-phone"),
        )
        assertEquals(
            expected = 120_000_000L,
            actual = store.resolve(clientKey = "device-tv").maxBitrateBps,
        )
    }

    @Test
    fun `Sessions Capabilities and PlaybackInfo cache per DeviceId, ignore bad profiles, and isolate keyless calls`() =
        testApplication {
            val media = ProbedMedia(
                container = "matroska,webm",
                video = MediaTrack.Video(
                    index = 0,
                    codec = "h264",
                ),
                audio = listOf(
                    MediaTrack.Audio(
                        index = 1,
                        codec = "aac",
                        language = "eng",
                    ),
                ),
                durationSeconds = 6000.0,
            )
            val core = FakeCore().apply {
                addTitle(
                    type = MediaType.MOVIE,
                    tmdbId = 42,
                    name = "Sample Movie",
                )
                sourcesByTarget[PlayTarget.Movie(42)] = listOf(
                    Source(
                        id = "s1",
                        releaseName = "Sample.Movie.2024.1080p.WEB-DL.x264-GroupA",
                        sizeBytes = 4_000_000_000L,
                        ageDays = 1,
                        resolution = 1080,
                        previouslyFailed = false,
                    ),
                )
                probes["stream1"] = media
                trackChoices[media] = TrackChoice(
                    audioIndex = 1,
                    subtitleIndex = null,
                )
            }
            val capabilities = ClientCapabilitiesStore()
            val sessions = PlaybackSessions(core = core)
            val coordinator = PlaybackCoordinator(
                core = core,
                sessions = sessions,
            )
            val images = ItemImages()
            val catalog = BrowseCatalog(
                core = core,
                images = images,
            )
            val clientRoutes = ClientRoutes(
                core = core,
                capabilities = capabilities,
            )
            val playbackRoutes = PlaybackRoutes(
                coordinator = coordinator,
                capabilities = capabilities,
            )
            val libraryRoutes = LibraryRoutes(
                core = core,
                images = images,
                catalog = catalog,
                titles = TitleLists(
                    core = core,
                    images = images,
                ),
                playback = coordinator,
                capabilities = capabilities,
            )

            application {
                routing {
                    clientRoutes.mount(this)
                    playbackRoutes.mount(this)
                    libraryRoutes.mount(this)
                }
            }

            val phoneAuth = """MediaBrowser Client="App", Device="Phone", DeviceId="dev-phone", Token="shared-tok""""
            val tvAuth = """MediaBrowser Client="App", Device="TV", DeviceId="dev-tv", Token="shared-tok""""
            val movieId = ItemRef.Movie(42).id()

            // Malformed body on Sessions/Capabilities/Full still succeeds cleanly.
            val badResponse = client.post("/Sessions/Capabilities/Full") {
                header(HttpHeaders.Authorization, phoneAuth)
                contentType(ContentType.Application.Json)
                setBody("{not-json")
            }
            assertEquals(HttpStatusCode.NoContent, badResponse.status)

            // Valid capabilities payload is cached under dev-phone only.
            val capResponse = client.post("/Sessions/Capabilities/Full") {
                header(HttpHeaders.Authorization, phoneAuth)
                contentType(ContentType.Application.Json)
                setBody(
                    """
                    {
                      "DeviceProfile": {
                        "MaxStreamingBitrate": 25000000,
                        "DirectPlayProfiles": [
                          { "Type": "Video", "VideoCodec": "h264,hevc" }
                        ]
                      }
                    }
                    """.trimIndent(),
                )
            }
            assertEquals(HttpStatusCode.NoContent, capResponse.status)

            // Item detail for dev-phone uses cached capabilities; api_key-only request (no DeviceId) does not.
            assertEquals(
                HttpStatusCode.OK,
                client.get("/Items/$movieId") { header(HttpHeaders.Authorization, phoneAuth) }.status,
            )
            assertEquals(
                expected = ClientCapabilities(
                    maxBitrateBps = 25_000_000L,
                    supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC),
                ),
                actual = core.sourceCalls.last().second,
            )

            assertEquals(
                HttpStatusCode.OK,
                client.get("/Items/$movieId?api_key=shared-tok").status,
            )
            assertEquals(
                expected = ClientCapabilities.NONE,
                actual = core.sourceCalls.last().second,
            )

            // Partial PlaybackInfo DeviceProfile (bitrate only, null DirectPlayProfiles) preserves cached codecs.
            val playResponse = client.post("/Items/$movieId/PlaybackInfo?MaxStreamingBitrate=8000000") {
                header(HttpHeaders.Authorization, phoneAuth)
                contentType(ContentType.Application.Json)
                setBody(
                    """
                    {
                      "MaxStreamingBitrate": 15000000,
                      "DeviceProfile": { "MaxStreamingBitrate": 20000000, "DirectPlayProfiles": null }
                    }
                    """.trimIndent(),
                )
            }
            assertEquals(HttpStatusCode.OK, playResponse.status)
            assertEquals(
                expected = ClientCapabilities(
                    maxBitrateBps = 8_000_000L,
                    supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC),
                ),
                actual = core.plays.last().client,
            )

            // Malformed DeviceProfile in PlaybackInfo body does not drop MediaSourceId.
            val chosenMediaSourceId = sessions.mediaSourceIdFor(
                target = PlayTarget.Movie(42),
                sourceId = "s1",
            )
            core.probes["stream2"] = media
            val badProfileWithSource = client.post("/Items/$movieId/PlaybackInfo") {
                header(HttpHeaders.Authorization, phoneAuth)
                contentType(ContentType.Application.Json)
                setBody(
                    """
                    {
                      "MediaSourceId": "$chosenMediaSourceId",
                      "MaxStreamingBitrate": "not-a-number",
                      "DeviceProfile": "invalid"
                    }
                    """.trimIndent(),
                )
            }
            assertEquals(HttpStatusCode.OK, badProfileWithSource.status)
            assertEquals(
                expected = "s1",
                actual = core.plays.last().sourceId,
            )

            // PlaybackInfo DeviceProfile from dev-tv is recorded for subsequent item-detail requests.
            val tvPlayResponse = client.post("/Items/$movieId/PlaybackInfo") {
                header(HttpHeaders.Authorization, tvAuth)
                contentType(ContentType.Application.Json)
                setBody(
                    """
                    {
                      "DeviceProfile": {
                        "MaxStreamingBitrate": 100000000,
                        "DirectPlayProfiles": [
                          { "Type": "Video", "VideoCodec": "h264,hevc,av1" }
                        ]
                      }
                    }
                    """.trimIndent(),
                )
            }
            assertEquals(HttpStatusCode.OK, tvPlayResponse.status)

            assertEquals(
                HttpStatusCode.OK,
                client.get("/Items/$movieId") { header(HttpHeaders.Authorization, tvAuth) }.status,
            )
            assertEquals(
                expected = ClientCapabilities(
                    maxBitrateBps = 100_000_000L,
                    supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC, VideoCodec.AV1),
                ),
                actual = core.sourceCalls.last().second,
            )
        }
}
