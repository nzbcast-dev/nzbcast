package nzbcast.jellyfin.http

import io.ktor.http.headersOf
import io.ktor.http.parametersOf
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.id
import nzbcast.jellyfin.shouldLogUnanswered
import nzbcast.shared.playback.PlayTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SignInRequiredTest {
    @Test
    fun `finding the server, signing in and images need no token, browsing and playing do`() {
        listOf(
            "/System/Info/Public",
            "/users/authenticatebyname",
            "/Items/2100000001000000000000000000000/Images/Primary",
            "/Users/6e7a62636173740000000000000000b2/Images/Primary",
            "/UserImage",
            "/Branding/Splashscreen",
            "/socket",
            "/jellyfin/System/Info/Public",
            "/jellyfin/users/authenticatebyname",
            "/jellyfin/Items/2100000001000000000000000000000/Images/Primary",
            "/jellyfin/Users/6e7a62636173740000000000000000b2/Images/Primary",
            "/jellyfin/UserImage",
            "/jellyfin/Branding/Splashscreen",
            "/jellyfin/socket",
        ).forEach { assertTrue(isPublicPath(it), it) }
        listOf(
            "/Users/Me",
            "/Items/2100000001000000000000000000000/PlaybackInfo",
            "/Videos/2100000001000000000000000000000/stream.mkv",
            "/jellyfin/Users/Me",
            "/jellyfin/Items/2100000001000000000000000000000/PlaybackInfo",
            "/jellyfin/Videos/2100000001000000000000000000000/stream.mkv",
        ).forEach { assertFalse(isPublicPath(it), it) }
    }

    @Test
    fun `server-owned paths are excluded from Jellyfin CORS and unanswered route logs`() {
        listOf(
            "/",
            "/settings",
            "/settings/backup",
            "/signin",
            "/logs",
            "/logs.txt",
            "/logs/request-logging",
            "/health",
            "/stream/abc123",
        ).forEach { path ->
            assertTrue(isServerPath(path), path)
            assertFalse(shouldLogUnanswered(path), path)
        }
        listOf("/System/Info", "/Items", "/jellyfin/Items").forEach { path ->
            assertFalse(isServerPath(path), path)
            assertTrue(shouldLogUnanswered(path), path)
        }

        assertFalse(shouldLogUnanswered("/favicon.ico"))
        assertFalse(shouldLogUnanswered("/robots.txt"))
        assertTrue(shouldLogUnanswered("/Library/MediaFolders"))
    }

    @Test
    fun `the token comes from the MediaBrowser header, a token header or the api_key query`() {
        assertEquals(
            expected = "abc",
            actual = jellyfinToken(
                headers = headersOf("Authorization", """MediaBrowser Client="Swiftfin", DeviceId="d", Token="abc""""),
                query = parametersOf(),
            ),
        )
        assertEquals(
            expected = "abc",
            actual = jellyfinToken(
                headers = headersOf("Authorization", "MediaBrowser DeviceId=iPadOS_1, Token=abc, Version=1.7.2"),
                query = parametersOf(),
            ),
        )
        assertEquals(
            expected = "def",
            actual = jellyfinToken(
                headers = headersOf("X-Emby-Token", "def"),
                query = parametersOf(),
            ),
        )
        assertEquals(
            expected = "ghi",
            actual = jellyfinToken(
                headers = headersOf(),
                query = parametersOf("api_key", "ghi"),
            ),
        )
    }

    @Test
    fun `active mediaSourceId allows video stream paths only for the matching active item`() {
        val episodeTarget = PlayTarget.Episode(
            tmdbId = 95480,
            season = 6,
            episode = 2,
        )
        val otherEpisodeId = ItemRef.Episode(
            tmdbId = 95480,
            season = 6,
            episode = 3,
        ).id()
        val activeCheck: (PlayTarget, String) -> Boolean = { target, mediaSourceId ->
            target == episodeTarget && mediaSourceId == "media-source-123"
        }
        val query = parametersOf(
            name = "mediaSourceId",
            value = "media-source-123",
        )

        assertTrue(
            hasActiveStreamAccess(
                path = "/Videos/23000174-f800-0600-0200-000000000000/stream",
                query = query,
                hasActiveStream = activeCheck,
            ),
        )
        assertTrue(
            hasActiveStreamAccess(
                path = "/jellyfin/Videos/23000174-f800-0600-0200-000000000000/stream.mkv",
                query = query,
                hasActiveStream = activeCheck,
            ),
        )
        assertFalse(
            hasActiveStreamAccess(
                path = "/Videos/$otherEpisodeId/stream",
                query = query,
                hasActiveStream = activeCheck,
            ),
        )
        assertFalse(
            hasActiveStreamAccess(
                path = "/Videos/23000174-f800-0600-0200-000000000000/stream",
                query = query,
                hasActiveStream = { _, _ -> false },
            ),
        )
        assertFalse(
            hasActiveStreamAccess(
                path = "/Videos/23000174-f800-0600-0200-000000000000/stream",
                query = parametersOf(),
                hasActiveStream = activeCheck,
            ),
        )
        assertFalse(
            hasActiveStreamAccess(
                path = "/Items/23000174-f800-0600-0200-000000000000/PlaybackInfo",
                query = query,
                hasActiveStream = activeCheck,
            ),
        )
    }
}
