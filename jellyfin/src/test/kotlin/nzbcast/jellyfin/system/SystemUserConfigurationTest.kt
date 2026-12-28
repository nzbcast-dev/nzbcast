package nzbcast.jellyfin.system

import kotlinx.coroutines.runBlocking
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
    fun `user dto reflects server playback preferences`() {
        val core = FakeCore().apply {
            preferences = PlaybackPreferences(
                audioLanguage = "fre",
                subtitleLanguage = "spa",
                subtitlesAlways = true,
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
    }

    @Test
    fun `original audio and default subtitles map to Smart mode`() {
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
    }

    @Test
    fun `updating configuration forwards mapped preferences to core`() = runBlocking {
        val core = FakeCore()
        val routes = SystemRoutes(core)
        val payload = JellyfinJson.decodeFromString<UserConfiguration>(
            """
            {
                "AudioLanguagePreference": "ger",
                "PlayDefaultAudioTrack": false,
                "SubtitleLanguagePreference": "fre",
                "SubtitleMode": "Always"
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
                ),
            ),
            actual = core.preferenceUpdates,
        )
    }

    @Test
    fun `PlayDefaultAudioTrack and null subtitle language map to original audio`() = runBlocking {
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
    }
}
