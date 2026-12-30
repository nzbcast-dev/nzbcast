package nzbcast.server.sources

import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.VideoCodec
import java.time.ZonedDateTime
import kotlin.io.path.createTempFile
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class SourceParsingTest {
    private val now = ZonedDateTime.parse("2026-12-07T00:00:00Z")

    private fun item(
        guid: String,
        title: String,
        daysOld: Long? = 10,
        sizeBytes: Long = 1,
    ) = NewznabItem(
        guid = guid,
        title = title,
        link = "https://indexer/get/$guid",
        sizeBytes = sizeBytes,
        published = daysOld?.let { now.minusDays(it) },
    )

    @Test
    fun `ranking prefers 1080p then newest and drops discs and puts failures last`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "uhd", title = "Movie.2021.2160p.WEB-DL.x265"),
                item(guid = "hd-old", title = "Movie.2021.1080p.BluRay.x264", daysOld = 900),
                item(guid = "hd-new", title = "Movie.2021.1080p.WEB-DL.x264", daysOld = 30),
                item(guid = "disc", title = "Movie.2021.NTSC.DVD9.DD5.1"),
                item(guid = "hd-failed", title = "Movie.2021.1080p.WEB.H264", daysOld = 1),
            ),
            failedIds = setOf("hd-failed"),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
        )

        assertEquals(
            expected = listOf("hd-new", "hd-old", "uhd", "hd-failed"),
            actual = ranked.map { it.id },
        )
        assertEquals(
            expected = 2160,
            actual = ranked.first { it.id == "uhd" }.resolution,
        )
    }

    @Test
    fun `ranking drops dubs and puts multi language after English`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "multi", title = "Show.S01E02.MULTi.VFF.1080p.NF.WEB.H265", daysOld = 1),
                item(guid = "french", title = "Show.S01E02.FRENCH.1080p.WEB.H264", daysOld = 1),
                item(guid = "fr", title = "Show.S01E02.FR.HDTV-720p.AAC.2.0.x264-2B1C", daysOld = 1),
                item(guid = "ita-eng", title = "Show.S01E02.1080p.ITA-ENG.WEBRip.x265", daysOld = 5),
                item(guid = "english", title = "Show.S01E02.1080p.NF.WEB-DL.x264", daysOld = 300),
            ),
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
        )

        assertEquals(
            expected = listOf("ita-eng", "english", "multi"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `another language keeps its dubs first and drops others`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "untagged", title = "Show.S01E02.1080p.NF.WEB-DL.x264", daysOld = 1),
                item(guid = "multi", title = "Show.S01E02.MULTi.VFF.1080p.NF.WEB.H265", daysOld = 1),
                item(guid = "french", title = "Show.S01E02.FRENCH.1080p.WEB.H264", daysOld = 300),
                item(guid = "german", title = "Show.S01E02.GERMAN.1080p.WEB.H264", daysOld = 1),
                item(guid = "vostfr", title = "Show.S01E02.VOSTFR.1080p.WEB.H264", daysOld = 1),
            ),
            failedIds = emptySet(),
            now = now,
            language = Language.FRENCH,
            untaggedFits = false,
        )

        assertEquals(
            expected = listOf("french", "multi", "untagged"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `an original language releases never name drops every dub and keeps untagged first`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "french", title = "Sample.Series.S01E01.FR.HDTV-720p.AAC.2.0.x264-2B1C", daysOld = 1),
                item(guid = "vostfr", title = "Sample.Series.S01E01.VOSTFR.1080p.WEB.H264", daysOld = 1),
                item(guid = "dual", title = "Sample.Series.S01E01.DUAL.1080p.WEB.H264", daysOld = 1),
                item(guid = "untagged", title = "[GroupA] Sample Series - 01 (1080p)", daysOld = 300),
            ),
            failedIds = emptySet(),
            now = now,
            language = null,
            untaggedFits = true,
        )

        assertEquals(
            expected = listOf("untagged", "dual"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `words in a title are not read as tags`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "italian-word", title = "Italian.Recipe.2020.1080p.BluRay.x264"),
                item(guid = "french-word", title = "French.Story.2021.1080p.WEB-DL"),
                item(guid = "trilogy", title = "Trilogy.of.Tales.2018.1080p.BluRay"),
                item(guid = "collection", title = "Collection.Notes.S01E01.1080p.WEB"),
                item(guid = "dub", title = "Italian.Recipe.2020.iTALiAN.1080p.BluRay"),
                item(guid = "box-set", title = "Sample.Trilogy.2019-2023.1080p.BluRay"),
            ),
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
        )

        assertEquals(
            expected = listOf("italian-word", "french-word", "trilogy", "collection"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `subtitle languages are not read as dubs`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "multi-sub", title = "[Group-B] Show - 01 [1080p][ENG][POR-BR][SPA][ITA][RUS]"),
                item(guid = "eng-sub", title = "Show.S01E01.1080p.WEB.Eng.Sub"),
                item(guid = "english-subs", title = "Show S01E01 1080p WEB English-Subs"),
            ),
            failedIds = emptySet(),
            now = now,
            language = null,
            untaggedFits = true,
        )

        assertEquals(
            expected = listOf("multi-sub", "eng-sub", "english-subs"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `preferred release group ranks first among live releases and falls back when failed or absent`() {
        val ranked = rankSources(
            items = listOf(
                item(guid = "other-new", title = "[GroupA] Show - 02 (1080p)", daysOld = 1),
                item(guid = "preferred-dual", title = "[GroupC] Show - 02 (1080p) [DUAL]", daysOld = 30),
                item(guid = "preferred-720", title = "[GroupC] Show - 02 (720p) [DUAL]", daysOld = 1),
                item(guid = "preferred-failed", title = "[GroupC] Show - 02 (1080p)", daysOld = 1),
            ),
            failedIds = setOf("preferred-failed"),
            now = now,
            language = null,
            untaggedFits = true,
            preferredReleaseGroup = "groupc",
        )

        assertEquals(
            expected = listOf("preferred-dual", "preferred-720", "other-new", "preferred-failed"),
            actual = ranked.map { it.id },
        )

        val fallback = rankSources(
            items = listOf(
                item(guid = "other-old", title = "Show.S01E02.1080p.WEB-TeamAlpha", daysOld = 20),
                item(guid = "other-new", title = "Show.S01E02.1080p.WEB-TeamBeta", daysOld = 2),
            ),
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            preferredReleaseGroup = "groupc",
        )

        assertEquals(
            expected = listOf("other-new", "other-old"),
            actual = fallback.map { it.id },
        )
    }

    @Test
    fun `max quality ranks resolutions at or below the cap highest first and higher resolutions last`() {
        val items = listOf(
            item(guid = "unknown", title = "Movie.2021.WEB-DL.x264"),
            item(guid = "sd", title = "Movie.2021.480p.WEB-DL.x264"),
            item(guid = "hd720", title = "Movie.2021.720p.WEB-DL.x264"),
            item(guid = "hd1080", title = "Movie.2021.1080p.WEB-DL.x264"),
            item(guid = "uhd", title = "Movie.2021.2160p.WEB-DL.x265"),
        )

        fun ranked(maxQuality: MaxQuality) = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(maxQuality = maxQuality),
        ).map { it.id }

        assertEquals(
            expected = listOf("uhd", "hd1080", "hd720", "sd", "unknown"),
            actual = ranked(MaxQuality.UHD_4K),
        )
        assertEquals(
            expected = listOf("hd1080", "hd720", "sd", "unknown", "uhd"),
            actual = ranked(MaxQuality.HD_1080P),
        )
        assertEquals(
            expected = listOf("hd720", "sd", "unknown", "hd1080", "uhd"),
            actual = ranked(MaxQuality.HD_720P),
        )
    }

    @Test
    fun `release attribute parser detects HDR, Dolby Vision, REMUX, and video codecs`() {
        val hybrid = parseReleaseAttributes(tagSection("Movie.2024.2160p.UHD.BluRay.REMUX.DV.HDR10+.HEVC-GroupA"))
        assertEquals(
            expected = ReleaseAttributes(
                isDolbyVision = true,
                isHdr = true,
                isRemux = true,
                codec = VideoCodec.HEVC,
            ),
            actual = hybrid,
        )

        val dvOnly = parseReleaseAttributes(tagSection("Show.S01E01.2160p.WEB-DL.DoVi.H.265-GroupB"))
        assertEquals(
            expected = ReleaseAttributes(
                isDolbyVision = true,
                isHdr = false,
                isRemux = false,
                codec = VideoCodec.HEVC,
            ),
            actual = dvOnly,
        )

        val av1Hlg = parseReleaseAttributes(tagSection("Movie.2024.1080p.WEB-DL.HLG.AV1-GroupC"))
        assertEquals(
            expected = ReleaseAttributes(
                isDolbyVision = false,
                isHdr = true,
                isRemux = false,
                codec = VideoCodec.AV1,
            ),
            actual = av1Hlg,
        )

        val dvHdr10p = parseReleaseAttributes(tagSection("Movie.2024.2160p.UHDRemux.DV.HDR10P.HEVC-GroupA"))
        assertEquals(
            expected = ReleaseAttributes(
                isDolbyVision = true,
                isHdr = true,
                isRemux = true,
                codec = VideoCodec.HEVC,
            ),
            actual = dvHdr10p,
        )

        val bdRemux = parseReleaseAttributes(tagSection("Movie.2024.1080p.BDRemux.AVC-GroupA"))
        assertEquals(
            expected = ReleaseAttributes(
                isDolbyVision = false,
                isHdr = false,
                isRemux = true,
                codec = VideoCodec.H264,
            ),
            actual = bdRemux,
        )

        val sdrH264 = parseReleaseAttributes(tagSection("Movie.2024.1080p.WEB-DL.x264-GroupD"))
        assertEquals(
            expected = ReleaseAttributes(
                isDolbyVision = false,
                isHdr = false,
                isRemux = false,
                codec = VideoCodec.H264,
            ),
            actual = sdrH264,
        )
    }

    @Test
    fun `HDR preference orders DV, HDR, hybrid, and SDR releases`() {
        val releases = listOf(
            item(guid = "sdr", title = "Movie.2024.2160p.WEB-DL.x265-GroupA", daysOld = 1),
            item(guid = "dv-only", title = "Movie.2024.2160p.WEB-DL.DV.x265-GroupA", daysOld = 2),
            item(guid = "hdr", title = "Movie.2024.2160p.WEB-DL.HDR10.x265-GroupA", daysOld = 3),
            item(guid = "hybrid", title = "[GroupA] Sample Movie (2024) [2160p][DV][HDR][HEVC]", daysOld = 4),
        )

        fun ranked(hdr: HdrPreference) = rankSources(
            items = releases,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(
                maxQuality = MaxQuality.UHD_4K,
                hdr = hdr,
            ),
        ).map { it.id }

        assertEquals(
            expected = listOf("hdr", "hybrid", "dv-only", "sdr"),
            actual = ranked(HdrPreference.PREFER_HDR),
        )
        assertEquals(
            expected = listOf("dv-only", "hybrid", "hdr", "sdr"),
            actual = ranked(HdrPreference.PREFER_DV),
        )
        assertEquals(
            expected = listOf("sdr", "hdr", "hybrid", "dv-only"),
            actual = ranked(HdrPreference.AVOID_DV),
        )
        assertEquals(
            expected = listOf("sdr", "dv-only", "hdr", "hybrid"),
            actual = ranked(HdrPreference.PREFER_SDR),
        )
    }

    @Test
    fun `REMUX and codec preferences reorder matching releases`() {
        val items = listOf(
            item(guid = "remux-hevc", title = "Movie.2024.1080p.BluRay.REMUX.HEVC-GroupA", daysOld = 5),
            item(guid = "web-h264", title = "Movie.2024.1080p.WEB-DL.x264-GroupA", daysOld = 3),
            item(guid = "web-av1", title = "Movie.2024.1080p.WEB-DL.AV1-GroupA", daysOld = 1),
        )

        fun ranked(
            remux: RemuxPreference = RemuxPreference.ANY,
            codec: CodecPreference = CodecPreference.ANY,
        ) = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(
                remux = remux,
                codec = codec,
            ),
        ).map { it.id }

        assertEquals(
            expected = listOf("remux-hevc", "web-av1", "web-h264"),
            actual = ranked(remux = RemuxPreference.PREFER),
        )
        assertEquals(
            expected = listOf("web-av1", "web-h264", "remux-hevc"),
            actual = ranked(remux = RemuxPreference.AVOID),
        )
        assertEquals(
            expected = listOf("web-h264", "web-av1", "remux-hevc"),
            actual = ranked(codec = CodecPreference.PREFER_H264),
        )
        assertEquals(
            expected = listOf("remux-hevc", "web-av1", "web-h264"),
            actual = ranked(codec = CodecPreference.PREFER_HEVC),
        )
        assertEquals(
            expected = listOf("web-av1", "web-h264", "remux-hevc"),
            actual = ranked(codec = CodecPreference.PREFER_AV1),
        )
        assertEquals(
            expected = listOf("web-h264", "remux-hevc", "web-av1"),
            actual = ranked(codec = CodecPreference.AVOID_AV1),
        )
    }

    @Test
    fun `size and age caps soft-demote releases over the limit while keeping unknown values unpenalized`() {
        val gb = 1_000_000_000L
        val items = listOf(
            item(guid = "huge-new", title = "Movie.2024.1080p.WEB-DL.x264-GroupA", daysOld = 1, sizeBytes = 30 * gb),
            item(guid = "small-old", title = "Movie.2024.1080p.WEB-DL.x264-GroupB", daysOld = 400, sizeBytes = 5 * gb),
            item(guid = "small-new", title = "Movie.2024.1080p.WEB-DL.x264-GroupC", daysOld = 20, sizeBytes = 8 * gb),
            item(guid = "unknown", title = "Movie.2024.1080p.WEB-DL.x264-GroupD", daysOld = null, sizeBytes = 0),
            item(guid = "small-720p", title = "Movie.2024.720p.WEB-DL.x264-GroupE", daysOld = 1, sizeBytes = 2 * gb),
        )

        val ranked = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(
                maxSizeGb = 10,
                maxAgeDays = 100,
            ),
        )

        assertEquals(
            expected = listOf("small-new", "unknown", "small-old", "huge-new", "small-720p"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `blocked groups are excluded and preferred groups break ties after format before age`() {
        val items = listOf(
            item(guid = "blocked", title = "[Bad Group] Movie (2024) 1080p WEB-DL x265", daysOld = 1),
            item(guid = "other-new", title = "Movie.2024.1080p.WEB-DL.x265-GroupC", daysOld = 2),
            item(guid = "pref-second", title = "Movie.2024.1080p.WEB-DL.x265-GroupB", daysOld = 10),
            item(guid = "pref-first", title = "[Group One] Movie (2024) 1080p WEB-DL x265", daysOld = 50),
            item(guid = "pref-wrong-res", title = "[Group One] Movie (2024) 720p WEB-DL x265", daysOld = 1),
            item(guid = "clamped", title = "Movie.2024.720p.WEB-DL.x264-SeriesGroup", daysOld = 99),
        )

        val ranked = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            preferredReleaseGroup = "seriesgroup",
            ranking = RankingPreferences(
                preferredGroups = listOf("group one", "groupb"),
                blockedGroups = setOf("bad group"),
            ),
        )

        assertEquals(
            expected = listOf("clamped", "pref-first", "pref-second", "other-new", "pref-wrong-res"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `client max bitrate soft-demotes heavy releases below fitting lower resolutions and still falls back`() {
        val mb = 1_000_000L
        // 100 minutes = 6000 seconds -> 10 Mbps cap is 7500 MB.
        val items = listOf(
            item(
                guid = "4k-heavy",
                title = "Movie.2024.2160p.WEB-DL.x265-GroupA",
                daysOld = 1,
                sizeBytes = 30_000 * mb,
            ),
            item(
                guid = "1080p-fits",
                title = "Movie.2024.1080p.WEB-DL.x265-GroupB",
                daysOld = 2,
                sizeBytes = 6_000 * mb,
            ),
            item(
                guid = "720p-fits",
                title = "Movie.2024.720p.WEB-DL.x264-GroupC",
                daysOld = 1,
                sizeBytes = 2_000 * mb,
            ),
            item(
                guid = "unknown-size",
                title = "Movie.2024.1080p.WEB-DL.x265-GroupD",
                daysOld = 5,
                sizeBytes = 0,
            ),
        )

        val capped = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(maxQuality = MaxQuality.UHD_4K),
            client = ClientCapabilities(maxBitrateBps = 10_000_000L),
            runtimeMinutes = 100,
        )

        assertEquals(
            expected = listOf("1080p-fits", "unknown-size", "720p-fits", "4k-heavy"),
            actual = capped.map { it.id },
        )

        // When every release exceeds the cap, none are dropped and the lightest stream wins.
        val veryTight = rankSources(
            items = items.filter { it.sizeBytes > 0 },
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(maxQuality = MaxQuality.UHD_4K),
            client = ClientCapabilities(maxBitrateBps = 500_000L),
            runtimeMinutes = 100,
        )

        assertEquals(
            expected = listOf("720p-fits", "1080p-fits", "4k-heavy"),
            actual = veryTight.map { it.id },
        )

        // Unknown runtime leaves bitrate neutral.
        val unknownRuntime = rankSources(
            items = items.filter { it.sizeBytes > 0 },
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(maxQuality = MaxQuality.UHD_4K),
            client = ClientCapabilities(maxBitrateBps = 10_000_000L),
            runtimeMinutes = null,
        )

        assertEquals(
            expected = listOf("4k-heavy", "1080p-fits", "720p-fits"),
            actual = unknownRuntime.map { it.id },
        )
    }

    @Test
    fun `client unsupported codecs soft-demote above resolution while untagged codecs stay neutral`() {
        val items = listOf(
            item(guid = "4k-av1", title = "Movie.2024.2160p.WEB-DL.AV1-GroupA", daysOld = 1),
            item(guid = "4k-hevc", title = "Movie.2024.2160p.WEB-DL.x265-GroupB", daysOld = 2),
            item(guid = "1080p-h264", title = "Movie.2024.1080p.WEB-DL.x264-GroupC", daysOld = 3),
            item(guid = "1080p-untagged", title = "Movie.2024.1080p.WEB-DL-GroupD", daysOld = 1),
        )

        val h264Only = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(maxQuality = MaxQuality.UHD_4K),
            client = ClientCapabilities(supportedVideoCodecs = setOf(VideoCodec.H264)),
        )

        assertEquals(
            expected = listOf("1080p-untagged", "1080p-h264", "4k-av1", "4k-hevc"),
            actual = h264Only.map { it.id },
        )

        val noAv1 = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            ranking = RankingPreferences(maxQuality = MaxQuality.UHD_4K),
            client = ClientCapabilities(supportedVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC)),
        )

        assertEquals(
            expected = listOf("4k-hevc", "1080p-untagged", "1080p-h264", "4k-av1"),
            actual = noAv1.map { it.id },
        )
    }

    @Test
    fun `unsupported codec outranks excess bitrate when both client limits apply`() {
        val mb = 1_000_000L
        // 100 minutes = 6000 seconds -> 10 Mbps cap is 7500 MB.
        val items = listOf(
            item(
                guid = "small-av1",
                title = "Movie.2024.1080p.WEB-DL.AV1-GroupA",
                daysOld = 1,
                sizeBytes = 3_000 * mb,
            ),
            item(
                guid = "heavy-h264",
                title = "Movie.2024.1080p.WEB-DL.x264-GroupB",
                daysOld = 1,
                sizeBytes = 15_000 * mb,
            ),
            item(
                guid = "light-h264",
                title = "Movie.2024.1080p.WEB-DL.x264-GroupC",
                daysOld = 1,
                sizeBytes = 12_000 * mb,
            ),
        )

        val ranked = rankSources(
            items = items,
            failedIds = emptySet(),
            now = now,
            language = Language.ENGLISH,
            untaggedFits = true,
            client = ClientCapabilities(
                maxBitrateBps = 10_000_000L,
                supportedVideoCodecs = setOf(VideoCodec.H264),
            ),
            runtimeMinutes = 100,
        )

        // Both H.264 releases beat small AV1 despite exceeding the bitrate cap, lightest H.264 first.
        assertEquals(
            expected = listOf("light-h264", "heavy-h264", "small-av1"),
            actual = ranked.map { it.id },
        )
    }

    @Test
    fun `Newznab results parse`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:newznab="http://www.newznab.com/DTD/2010/feeds/attributes/"><channel>
              <item>
                <title>Sample.Movie.2020.1080p.BluRay.x264</title>
                <guid isPermaLink="true">https://indexer/details/abc</guid>
                <link>https://indexer/get/abc?apikey=k</link>
                <pubDate>Thu, 03 Sep 2026 10:00:00 +0000</pubDate>
                <enclosure url="https://indexer/get/abc" length="12345" type="application/x-nzb"/>
              </item>
            </channel></rss>
        """.trimIndent()

        val items = parseNewznab(xml)

        assertEquals(
            expected = listOf("Sample.Movie.2020.1080p.BluRay.x264" to 12345L),
            actual = items.map { it.title to it.sizeBytes },
        )
    }

    @Test
    fun `Newznab results cannot pull in a local file`() {
        val secret = createTempFile().apply { writeText("secret") }
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE rss [<!ENTITY leak SYSTEM "${secret.toUri()}">]>
            <rss version="2.0"><channel>
              <item><title>&leak;</title><guid>g</guid><link>https://indexer/get/g</link></item>
            </channel></rss>
        """.trimIndent()

        assertFails { parseNewznab(xml) }
    }
}
