package nzbcast.server

import nzbcast.server.settings.ALWAYS_SUBTITLE_MODE
import nzbcast.server.settings.KEY_NZBCAST_HIDE_PLAYED_IN_LATEST
import nzbcast.server.settings.KEY_NZBCAST_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY
import nzbcast.server.settings.KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS
import nzbcast.server.settings.KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLES
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLE_LANGUAGE
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.readEnvironment
import nzbcast.server.settings.writeEnvironment
import nzbcast.server.settings.writePlaybackPreferences
import nzbcast.server.sources.Language
import nzbcast.server.sources.LanguagePreferences
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackPreferencesStoreTest {
    @Test
    fun `update persists languages and behavior to server env while preserving unrelated keys`() {
        val file = createTempDirectory().resolve("server.env")
        writeEnvironment(
            file = file,
            values = mapOf(
                KEY_TMDB_READ_TOKEN to "keep-me",
                KEY_NZBCAST_LANGUAGE to "de",
                KEY_NZBCAST_SUBTITLES to ALWAYS_SUBTITLE_MODE,
            ),
        )
        val store = PlaybackPreferencesStore(
            initialLanguages = LanguagePreferences(
                audio = Language.GERMAN,
                subtitles = Language.GERMAN,
                subtitlesAlways = true,
            ),
            initialBehavior = PlaybackBehavior(
                enableNextEpisodeAutoPlay = true,
                hidePlayedInLatest = true,
            ),
            persist = { languages, behavior ->
                writePlaybackPreferences(
                    file = file,
                    languages = languages,
                    behavior = behavior,
                )
            },
        )

        store.update(
            languages = LanguagePreferences(
                audio = Language.FRENCH,
                subtitles = Language.SPANISH,
                subtitlesAlways = true,
            ),
            behavior = PlaybackBehavior(
                enableNextEpisodeAutoPlay = false,
                hidePlayedInLatest = false,
                rememberAudioSelections = false,
                rememberSubtitleSelections = false,
            ),
        )

        val saved = readEnvironment(file)
        assertEquals(
            expected = "keep-me",
            actual = saved[KEY_TMDB_READ_TOKEN],
        )
        assertEquals(
            expected = "fr",
            actual = saved[KEY_NZBCAST_LANGUAGE],
        )
        assertEquals(
            expected = "es",
            actual = saved[KEY_NZBCAST_SUBTITLE_LANGUAGE],
        )
        assertEquals(
            expected = ALWAYS_SUBTITLE_MODE,
            actual = saved[KEY_NZBCAST_SUBTITLES],
        )
        assertEquals(
            expected = "false",
            actual = saved[KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY],
        )
        assertEquals(
            expected = "false",
            actual = saved[KEY_NZBCAST_HIDE_PLAYED_IN_LATEST],
        )
        assertEquals(
            expected = "false",
            actual = saved[KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS],
        )
        assertEquals(
            expected = "false",
            actual = saved[KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS],
        )
        val [languages, behavior] = store.current()
        assertEquals(
            expected = Language.FRENCH,
            actual = languages.audio,
        )
        assertFalse(behavior.enableNextEpisodeAutoPlay)
        assertFalse(behavior.hidePlayedInLatest)

        store.update(
            languages = LanguagePreferences(
                audio = null,
                subtitles = Language.ENGLISH,
                subtitlesAlways = false,
            ),
            behavior = PlaybackBehavior(
                enableNextEpisodeAutoPlay = true,
                hidePlayedInLatest = true,
            ),
        )

        val reset = readEnvironment(file)
        assertEquals(
            expected = "keep-me",
            actual = reset[KEY_TMDB_READ_TOKEN],
        )
        assertNull(reset[KEY_NZBCAST_LANGUAGE])
        assertEquals(
            expected = "en",
            actual = reset[KEY_NZBCAST_SUBTITLE_LANGUAGE],
        )
        assertNull(reset[KEY_NZBCAST_SUBTITLES])
        assertEquals(
            expected = "true",
            actual = reset[KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY],
        )
        assertEquals(
            expected = "true",
            actual = reset[KEY_NZBCAST_HIDE_PLAYED_IN_LATEST],
        )
        assertFalse(store.languages().subtitlesAlways)
        assertTrue(store.behavior().enableNextEpisodeAutoPlay)
        assertTrue(store.behavior().hidePlayedInLatest)
    }

    @Test
    fun `settings parses synced playback flags with true defaults`() {
        val defaults = Settings.fromEnvironment(
            processEnvironment = mapOf("NZBCAST_CONFIG_DIR" to createTempDirectory().toString()),
        )
        assertTrue(defaults.nextEpisodeAutoPlay)
        assertTrue(defaults.hidePlayedInLatest)
        assertTrue(defaults.rememberAudioSelections)
        assertTrue(defaults.rememberSubtitleSelections)

        val disabled = Settings.fromEnvironment(
            processEnvironment = mapOf(
                "NZBCAST_CONFIG_DIR" to createTempDirectory().toString(),
                KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY to "false",
                KEY_NZBCAST_HIDE_PLAYED_IN_LATEST to "false",
                KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS to "false",
                KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS to "false",
            ),
        )
        assertFalse(disabled.nextEpisodeAutoPlay)
        assertFalse(disabled.hidePlayedInLatest)
        assertFalse(disabled.rememberAudioSelections)
        assertFalse(disabled.rememberSubtitleSelections)
    }
}
