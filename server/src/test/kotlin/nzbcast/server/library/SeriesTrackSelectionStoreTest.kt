package nzbcast.server.library

import kotlinx.coroutines.test.runTest
import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleSummary
import nzbcast.server.sources.testDatabase
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SeriesTrackSelectionStoreTest {
    @Test
    fun `persists audio and subtitle selections independently across database reopens`() = runTest {
        val databaseFile = createTempDirectory().resolve("library.db")
        val firstStore = SeriesTrackSelectionStore(LibraryDatabase.open(databaseFile))

        firstStore.rememberAudio(
            tmdbId = 42,
            audioLanguage = "ENG",
            seriesName = "Sample Show",
        )
        assertEquals(
            expected = SeriesTrackSelection(
                tmdbId = 42,
                audioLanguage = "eng",
                subtitle = null,
                subtitleAudioLanguage = null,
                seriesName = "Sample Show",
            ),
            actual = firstStore.selectionFor(42),
        )

        firstStore.rememberSubtitle(
            tmdbId = 42,
            subtitle = SubtitleSelection.Track(
                language = "ENG",
                kind = SubtitleTrackKind.FORCED,
            ),
            audioLanguage = "JPN",
        )

        val reopened = SeriesTrackSelectionStore(LibraryDatabase.open(databaseFile))
        assertEquals(
            expected = SeriesTrackSelection(
                tmdbId = 42,
                audioLanguage = "eng",
                subtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.FORCED,
                ),
                subtitleAudioLanguage = "jpn",
                seriesName = "Sample Show",
            ),
            actual = reopened.selectionFor(42),
        )

        reopened.rememberSubtitle(
            tmdbId = 42,
            subtitle = SubtitleSelection.Off,
        )
        assertEquals(
            expected = SeriesTrackSelection(
                tmdbId = 42,
                audioLanguage = "eng",
                subtitle = SubtitleSelection.Off,
                subtitleAudioLanguage = null,
                seriesName = "Sample Show",
            ),
            actual = reopened.selectionFor(42),
        )
    }

    @Test
    fun `a saved subtitle choice follows an audio switch only while it is on screen`() = runTest {
        val store = SeriesTrackSelectionStore(testDatabase())
        store.rememberSubtitle(
            tmdbId = 42,
            subtitle = SubtitleSelection.Off,
            audioLanguage = "eng",
        )

        store.rememberAudio(
            tmdbId = 42,
            audioLanguage = "fre",
            playingSubtitle = SubtitleSelection.Track(
                language = "eng",
                kind = SubtitleTrackKind.DIALOGUE,
            ),
        )
        assertEquals("eng", store.selectionFor(42)?.subtitleAudioLanguage)

        store.rememberAudio(
            tmdbId = 42,
            audioLanguage = "ger",
            playingSubtitle = SubtitleSelection.Off,
        )
        assertEquals("ger", store.selectionFor(42)?.subtitleAudioLanguage)
    }

    @Test
    fun `lists selections newest first with MyList fallback names and supports clear and clearAll`() = runTest {
        val database = testDatabase()
        var now = 1_000L
        val store = SeriesTrackSelectionStore(
            database = database,
            clock = { now },
        )
        val myList = MyListStore(database)
        myList.add(
            TitleSummary(
                tmdbId = 10,
                type = MediaType.SHOW,
                name = "Fallback Show",
                year = 2024,
                posterUrl = null,
            ),
        )

        store.rememberAudio(
            tmdbId = 10,
            audioLanguage = "eng",
        )
        now = 2_000L
        store.rememberSubtitle(
            tmdbId = 20,
            subtitle = SubtitleSelection.Off,
            seriesName = "Second Show",
        )

        val all = store.listAll()
        assertEquals(
            expected = listOf(20, 10),
            actual = all.map { it.tmdbId },
        )
        assertEquals(
            expected = "Fallback Show",
            actual = all.last().seriesName,
        )

        store.clear(20)
        assertNull(store.selectionFor(20))
        assertEquals(1, store.listAll().size)

        store.clearAll()
        assertEquals(emptyList(), store.listAll())
    }

    @Test
    fun `rememberAudio updates subtitleAudioLanguage even when audioLanguage and seriesName are unchanged`() = runTest {
        val store = SeriesTrackSelectionStore(testDatabase())
        val dialogue = SubtitleSelection.Track(
            language = "eng",
            kind = SubtitleTrackKind.DIALOGUE,
        )

        store.rememberAudio(
            tmdbId = 42,
            audioLanguage = "eng",
            seriesName = "Sample Show",
        )
        store.rememberSubtitle(
            tmdbId = 42,
            subtitle = dialogue,
            audioLanguage = "jpn",
            seriesName = "Sample Show",
        )
        store.rememberAudio(
            tmdbId = 42,
            audioLanguage = "eng",
            playingSubtitle = dialogue,
            seriesName = "Sample Show",
        )

        assertEquals(
            expected = "eng",
            actual = store.selectionFor(42)?.subtitleAudioLanguage,
        )
    }
}
