package nzbcast.server.playback

import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import nzbcast.api.TrackChoice
import nzbcast.server.sources.equivalentTrackCodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackChoosingTest {
    private val english = listOf("en", "eng")
    private val japanese = listOf("ja", "jpn")

    private fun media(
        audio: List<String?>,
        subtitles: List<Pair<String?, Boolean>> = emptyList(),
    ) = ProbedMedia(
        container = "matroska,webm",
        video = MediaTrack.Video(
            index = 0,
            codec = "h264",
        ),
        audio = audio.mapIndexed { index, language ->
            MediaTrack.Audio(
                index = 1 + index,
                codec = "aac",
                language = language,
            )
        },
        durationSeconds = 1440.0,
        subtitles = subtitles.mapIndexed { index, [language, forced] ->
            MediaTrack.Subtitle(
                index = 10 + index,
                codec = "ass",
                language = language,
                forced = forced,
            )
        },
    )

    private fun choose(
        media: ProbedMedia,
        audio: List<String> = japanese,
        subtitlesAlways: Boolean = false,
    ) = chooseTracks(
        media = media,
        audioCodes = audio,
        subtitleCodes = english,
        subtitlesAlways = subtitlesAlways,
    )

    @Test
    fun `dual audio anime starts in Japanese with full English subtitles, not signs`() {
        val dual = media(
            audio = listOf("eng", "jpn"),
            subtitles = listOf("eng" to true, "eng" to false),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 2, subtitleIndex = 11),
            actual = choose(dual),
        )
    }

    @Test
    fun `a release without the audio language is rejected`() {
        assertNull(choose(media(audio = listOf("fre"), subtitles = listOf("eng" to false))))
    }

    @Test
    fun `foreign audio without full subtitles in the subtitle language is rejected`() {
        assertNull(choose(media(audio = listOf("jpn"))))
        assertNull(choose(media(audio = listOf("jpn"), subtitles = listOf("eng" to true, "fre" to false))))
    }

    @Test
    fun `untagged tracks count as a match`() {
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = choose(media(audio = listOf(null), subtitles = listOf("und" to false))),
        )
    }

    @Test
    fun `a title with no spoken language takes any audio and no full subtitles`() {
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = null),
            actual = choose(media(audio = listOf("fre"), subtitles = listOf("eng" to false)), audio = emptyList()),
        )
    }

    @Test
    fun `audio in the subtitle language starts with forced subtitles only, or full ones when always`() {
        val englishRelease = media(
            audio = listOf("eng"),
            subtitles = listOf("eng" to false, "eng" to true),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 11),
            actual = choose(englishRelease, audio = english),
        )
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = choose(englishRelease, audio = english, subtitlesAlways = true),
        )
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = null),
            actual = choose(media(audio = listOf("eng")), audio = english),
        )
    }

    @Test
    fun `prefers regular dialogue over commentary, dubtitles, and SDH`() {
        val release = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
            ),
            durationSeconds = 1440.0,
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "ass",
                    language = "eng",
                    title = "Commentary",
                    commentary = true,
                ),
                MediaTrack.Subtitle(
                    index = 11,
                    codec = "ass",
                    language = "eng",
                    title = "English (SDH)",
                    hearingImpaired = true,
                ),
                MediaTrack.Subtitle(
                    index = 12,
                    codec = "ass",
                    language = "eng",
                    title = "English [Dubtitles]",
                ),
                MediaTrack.Subtitle(
                    index = 13,
                    codec = "ass",
                    language = "eng",
                    title = "English (Full)",
                ),
            ),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 13),
            actual = choose(release),
        )
    }

    @Test
    fun `falls back to SDH when no regular dialogue track exists, but rejects commentary-only`() {
        val sdhOnly = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
            ),
            durationSeconds = 1440.0,
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "subrip",
                    language = "eng",
                    title = "SDH",
                    hearingImpaired = true,
                ),
            ),
        )
        val commentaryOnly = sdhOnly.copy(
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "subrip",
                    language = "eng",
                    title = "Commentary",
                    commentary = true,
                ),
            ),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = choose(sdhOnly),
        )
        assertNull(choose(commentaryOnly))
    }

    @Test
    fun `prefers SDH ahead of regular dialogue when preferHearingImpaired is enabled`() {
        val release = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
            ),
            durationSeconds = 1440.0,
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "subrip",
                    language = "eng",
                    title = "English (Full)",
                ),
                MediaTrack.Subtitle(
                    index = 11,
                    codec = "subrip",
                    language = "eng",
                    title = "English (SDH)",
                    hearingImpaired = true,
                ),
            ),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 11),
            actual = chooseTracks(
                media = release,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                preferHearingImpaired = true,
            ),
        )
    }

    @Test
    fun `remembered English dub picks English audio and forced signs instead of full dialogue subs`() {
        val dual = media(
            audio = listOf("jpn", "eng"),
            subtitles = listOf("eng" to false, "eng" to true),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 2, subtitleIndex = 11),
            actual = chooseTracks(
                media = dual,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("eng"),
            ),
        )
    }

    @Test
    fun `remembered audio falls back to global audio when release lacks the dub`() {
        val japaneseOnly = media(
            audio = listOf("jpn"),
            subtitles = listOf("eng" to false),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = chooseTracks(
                media = japaneseOnly,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("eng"),
            ),
        )
    }

    @Test
    fun `remembered subtitles off starts without subtitles even for foreign audio without subs`() {
        val japaneseNoSubs = media(audio = listOf("jpn"))

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = null),
            actual = chooseTracks(
                media = japaneseNoSubs,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = true,
                rememberedSubtitle = SubtitleSelection.Off,
            ),
        )
    }

    @Test
    fun `subtitles turned off for a dub come back when a release lacks that dub`() {
        val japaneseOnly = media(
            audio = listOf("jpn"),
            subtitles = listOf("eng" to false),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = chooseTracks(
                media = japaneseOnly,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("eng"),
                rememberedSubtitle = SubtitleSelection.Off,
                rememberedSubtitleAudioCodes = equivalentTrackCodes("eng"),
            ),
        )
    }

    @Test
    fun `remembered audio without needed subtitles gives way to the global choice`() {
        assertEquals(
            expected = TrackChoice(audioIndex = 2, subtitleIndex = null),
            actual = chooseTracks(
                media = media(audio = listOf("jpn", "eng")),
                audioCodes = english,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("jpn"),
            ),
        )
    }

    @Test
    fun `subtitles off for the original audio also fits untagged audio but a dub's choice does not`() {
        val untagged = media(
            audio = listOf(null),
            subtitles = listOf("eng" to false),
        )
        fun chooseWithSubtitlesOffFor(audioLanguage: String) = chooseTracks(
            media = untagged,
            audioCodes = japanese,
            subtitleCodes = english,
            subtitlesAlways = false,
            rememberedSubtitle = SubtitleSelection.Off,
            rememberedSubtitleAudioCodes = equivalentTrackCodes(audioLanguage),
        )

        assertNull(chooseWithSubtitlesOffFor("jpn")?.subtitleIndex)
        assertEquals(10, chooseWithSubtitlesOffFor("eng")?.subtitleIndex)
    }

    @Test
    fun `an exact language tag beats an equivalent one listed first`() {
        assertEquals(
            expected = TrackChoice(audioIndex = 2, subtitleIndex = 10),
            actual = chooseTracks(
                media = media(
                    audio = listOf("chi", "yue"),
                    subtitles = listOf("eng" to false),
                ),
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("yue"),
            ),
        )
        assertFalse("yue" in equivalentTrackCodes("chi"))
        assertTrue("zho" in equivalentTrackCodes("chi"))
    }

    @Test
    fun `remembered subtitles off with the remembered dub present stays off`() {
        val dual = media(
            audio = listOf("jpn", "eng"),
            subtitles = listOf("eng" to false, "eng" to true),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 2, subtitleIndex = null),
            actual = chooseTracks(
                media = dual,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("eng"),
                rememberedSubtitle = SubtitleSelection.Off,
            ),
        )
    }

    @Test
    fun `remembered subtitle track matches language and kind across ISO codes, falling back when absent`() {
        val release = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
            ),
            durationSeconds = 1440.0,
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "ass",
                    language = "en",
                    title = "English (Full)",
                ),
                MediaTrack.Subtitle(
                    index = 11,
                    codec = "ass",
                    language = "en",
                    title = "English (SDH)",
                    hearingImpaired = true,
                ),
                MediaTrack.Subtitle(
                    index = 12,
                    codec = "ass",
                    language = "en",
                    title = "Signs & Songs",
                    forced = true,
                ),
            ),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 12),
            actual = chooseTracks(
                media = release,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedSubtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.FORCED,
                ),
            ),
        )
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 11),
            actual = chooseTracks(
                media = release,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedSubtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.HEARING_IMPAIRED,
                ),
            ),
        )
        // Missing remembered language falls back to normal global dialogue selection.
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = chooseTracks(
                media = release,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedSubtitle = SubtitleSelection.Track(
                    language = "fre",
                    kind = SubtitleTrackKind.DIALOGUE,
                ),
            ),
        )
    }

    @Test
    fun `remembered full subtitle falls back across full kinds and untagged, while forced stays strict`() {
        val plainEnglish = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "eng",
                ),
            ),
            durationSeconds = 1440.0,
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "subrip",
                    language = "eng",
                    title = "English",
                ),
            ),
        )

        // Remembered SDH on English audio falls back to plain English dialogue instead of turning subtitles off.
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = chooseTracks(
                media = plainEnglish,
                audioCodes = english,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedSubtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.HEARING_IMPAIRED,
                ),
            ),
        )
        // Remembered forced track does not fall back to full dialogue when no forced track exists.
        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = null),
            actual = chooseTracks(
                media = plainEnglish,
                audioCodes = english,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedSubtitle = SubtitleSelection.Track(
                    language = "eng",
                    kind = SubtitleTrackKind.FORCED,
                ),
            ),
        )
    }

    @Test
    fun `remembered dub ignores audio commentary tracks`() {
        val japaneseWithEnglishCommentary = ProbedMedia(
            container = "matroska,webm",
            video = MediaTrack.Video(
                index = 0,
                codec = "hevc",
            ),
            audio = listOf(
                MediaTrack.Audio(
                    index = 1,
                    codec = "aac",
                    language = "jpn",
                ),
                MediaTrack.Audio(
                    index = 2,
                    codec = "aac",
                    language = "eng",
                    title = "Director Commentary",
                    commentary = true,
                ),
            ),
            durationSeconds = 1440.0,
            subtitles = listOf(
                MediaTrack.Subtitle(
                    index = 10,
                    codec = "ass",
                    language = "eng",
                ),
            ),
        )

        assertEquals(
            expected = TrackChoice(audioIndex = 1, subtitleIndex = 10),
            actual = chooseTracks(
                media = japaneseWithEnglishCommentary,
                audioCodes = japanese,
                subtitleCodes = english,
                subtitlesAlways = false,
                rememberedAudioCodes = equivalentTrackCodes("eng"),
            ),
        )
    }

    @Test
    fun `equivalentTrackCodes maps ISO 639-1 and ISO 639-2 codes in both directions`() {
        assertTrue("ja" in equivalentTrackCodes("jpn"))
        assertTrue("jpn" in equivalentTrackCodes("ja"))
        assertTrue("fr" in equivalentTrackCodes("fre"))
        assertTrue("fra" in equivalentTrackCodes("fre"))
        assertTrue("en" in equivalentTrackCodes("eng"))
    }
}
