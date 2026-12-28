package nzbcast.server.sources

import nzbcast.server.settings.ALWAYS_SUBTITLE_MODE
import nzbcast.server.settings.KEY_NZBCAST_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLES
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLE_LANGUAGE
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.readEnvironment
import nzbcast.server.settings.writeEnvironment
import nzbcast.server.settings.writeLanguagePreferences
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LanguagePreferencesStoreTest {
    @Test
    fun `update persists to server env while preserving unrelated keys`() {
        val file = createTempDirectory().resolve("server.env")
        writeEnvironment(
            file = file,
            values = mapOf(
                KEY_TMDB_READ_TOKEN to "keep-me",
                KEY_NZBCAST_LANGUAGE to "de",
                KEY_NZBCAST_SUBTITLES to ALWAYS_SUBTITLE_MODE,
            ),
        )
        val store = LanguagePreferencesStore(
            initial = LanguagePreferences(
                audio = Language.GERMAN,
                subtitles = Language.GERMAN,
                subtitlesAlways = true,
            ),
            persist = { updated ->
                writeLanguagePreferences(
                    file = file,
                    preferences = updated,
                )
            },
        )

        store.update(
            LanguagePreferences(
                audio = Language.FRENCH,
                subtitles = Language.SPANISH,
                subtitlesAlways = true,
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
            expected = Language.FRENCH,
            actual = store.current().audio,
        )

        store.update(
            LanguagePreferences(
                audio = null,
                subtitles = Language.ENGLISH,
                subtitlesAlways = false,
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
        assertFalse(store.current().subtitlesAlways)
    }
}
