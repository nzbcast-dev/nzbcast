package nzbcast.jellyfin.system

import kotlinx.coroutines.test.runTest
import nzbcast.api.PlaybackPreferences
import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.system.user.SubtitlePlaybackMode
import nzbcast.jellyfin.system.user.UserConfiguration
import nzbcast.jellyfin.system.user.UserDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SystemUserConfigurationTest {
    @Test
    fun `user dto reflects server playback preferences`() = runTest {
        val core = FakeCore().apply {
            preferences = PlaybackPreferences(
                audioLanguage = "fre",
                subtitleLanguage = "spa",
                subtitlesAlways = true,
                enableNextEpisodeAutoPlay = false,
                hidePlayedInLatest = false,
                rememberAudioSelections = false,
                rememberSubtitleSelections = false,
            )
        }
        val routes = SystemRoutes(core)

        val encoded = JellyfinJson.encodeToString(routes.user())
        val decoded = JellyfinJson.decodeFromString<UserDto>(encoded)

        assertEquals(
            expected = "fre",
            actual = decoded.configuration.audioLanguagePreference,
        )
        assertFalse(decoded.configuration.playDefaultAudioTrack)
        assertEquals(
            expected = "spa",
            actual = decoded.configuration.subtitleLanguagePreference,
        )
        assertEquals(
            expected = SubtitlePlaybackMode.ALWAYS,
            actual = decoded.configuration.subtitleMode,
        )
        assertFalse(decoded.configuration.enableNextEpisodeAutoPlay)
        assertFalse(decoded.configuration.hidePlayedInLatest)
        assertFalse(decoded.configuration.rememberAudioSelections)
        assertFalse(decoded.configuration.rememberSubtitleSelections)
    }

    @Test
    fun `original audio and default subtitles map to Smart mode`() = runTest {
        val core = FakeCore().apply {
            preferences = PlaybackPreferences(
                audioLanguage = null,
                subtitleLanguage = "eng",
                subtitlesAlways = false,
            )
        }
        val routes = SystemRoutes(core)

        val configuration = routes.user().configuration

        assertEquals(
            expected = "",
            actual = configuration.audioLanguagePreference,
        )
        assertTrue(configuration.playDefaultAudioTrack)
        assertEquals(
            expected = "eng",
            actual = configuration.subtitleLanguagePreference,
        )
        assertEquals(
            expected = SubtitlePlaybackMode.SMART,
            actual = configuration.subtitleMode,
        )
        assertTrue(configuration.enableNextEpisodeAutoPlay)
        assertTrue(configuration.hidePlayedInLatest)
    }

    @Test
    fun `updating configuration forwards mapped preferences and persists client fields`() = runTest {
        val core = FakeCore()
        val routes = SystemRoutes(core)
        val payload = JellyfinJson.decodeFromString<UserConfiguration>(
            """
            {
                "AudioLanguagePreference": "ger",
                "PlayDefaultAudioTrack": false,
                "SubtitleLanguagePreference": "fre",
                "SubtitleMode": "Always",
                "EnableNextEpisodeAutoPlay": false,
                "HidePlayedInLatest": false,
                "RememberAudioSelections": false,
                "RememberSubtitleSelections": true,
                "OrderedViews": ["10", "11"],
                "LatestItemsExcludes": ["13"]
            }
            """.trimIndent(),
        )

        routes.updateConfiguration(payload)

        assertEquals(
            expected = listOf(
                PlaybackPreferences(
                    audioLanguage = "ger",
                    subtitleLanguage = "fre",
                    subtitlesAlways = true,
                    enableNextEpisodeAutoPlay = false,
                    hidePlayedInLatest = false,
                    rememberAudioSelections = false,
                    rememberSubtitleSelections = true,
                ),
            ),
            actual = core.preferenceUpdates,
        )

        val loaded = routes.user().configuration
        assertFalse(loaded.rememberAudioSelections)
        assertTrue(loaded.rememberSubtitleSelections)
        assertEquals(
            expected = listOf("10", "11"),
            actual = loaded.orderedViews,
        )
        assertEquals(
            expected = listOf("13"),
            actual = loaded.latestItemsExcludes,
        )
        assertFalse(loaded.enableNextEpisodeAutoPlay)
        assertFalse(loaded.hidePlayedInLatest)

        // Mirrored server settings stay authoritative over the stored client JSON.
        core.preferences = core.preferences.copy(
            enableNextEpisodeAutoPlay = true,
            hidePlayedInLatest = true,
            rememberAudioSelections = true,
            rememberSubtitleSelections = false,
        )
        val refreshed = routes.user().configuration
        assertTrue(refreshed.enableNextEpisodeAutoPlay)
        assertTrue(refreshed.hidePlayedInLatest)
        assertTrue(refreshed.rememberAudioSelections)
        assertFalse(refreshed.rememberSubtitleSelections)
        assertEquals(
            expected = listOf("10", "11"),
            actual = refreshed.orderedViews,
        )
    }

    @Test
    fun `PlayDefaultAudioTrack and null subtitle language map to original audio`() = runTest {
        val core = FakeCore()
        val routes = SystemRoutes(core)
        val payload = JellyfinJson.decodeFromString<UserConfiguration>(
            """
            {
                "AudioLanguagePreference": "eng",
                "PlayDefaultAudioTrack": true,
                "SubtitleLanguagePreference": null,
                "SubtitleMode": "Smart"
            }
            """.trimIndent(),
        )

        routes.updateConfiguration(payload)

        val updated = core.preferenceUpdates.single()
        assertNull(updated.audioLanguage)
        assertEquals(
            expected = "",
            actual = updated.subtitleLanguage,
        )
        assertFalse(updated.subtitlesAlways)
        assertTrue(updated.enableNextEpisodeAutoPlay)
        assertTrue(updated.hidePlayedInLatest)
    }
}
