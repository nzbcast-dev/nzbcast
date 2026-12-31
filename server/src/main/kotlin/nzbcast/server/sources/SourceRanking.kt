package nzbcast.server.sources

import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.Source
import java.time.Duration
import java.time.ZonedDateTime

private const val BITS_PER_BYTE = 8L
private const val SECONDS_PER_MINUTE = 60L

private val RESOLUTION = Regex("""(?i)\b(2160|1080|720|576|480)[pi]\b""")

// Whole-disc releases are folders of VOB or BDMV files, and box sets hold several films; neither is one video.
private val NOT_ONE_VIDEO =
    Regex("""(?i)\b(DVD[59R]?|ISO|BDMV|COMPLETE[. ]BLU-?RAY|BD(25|50|66)|BoxSet|Box[. ]Set|Trilogy|Collection)\b""")

// A box set's years, "1999-2003", which come where one film's year would.
private val YEAR_RANGE = Regex("""\b(19|20)\d{2}-(19|20)\d{2}\b""")

// Subtitle languages, which say nothing of the audio: "[ENG][POR-BR][SPA]", "Eng Sub", "English-Subs".
private val SUBTITLE_LANGUAGES = Regex("""(?i)(\[[a-z]{2,3}(-[a-z]{2})?]){2,}|\b[a-z]+[ ._-]?subs?\b""")

// Where a release name's tags start: after its year or its season and episode.
private val TITLE_END = Regex("""(?i)\b((19|20)\d{2}|S\d{1,2}(E\d{1,4})?)\b""")

// Foreign audio in no listed language, or foreign subtitles burned in. Release names often carry a translated title
// too, which no list catches.
private val UNLISTED_FOREIGN = Regex("""(?i)\b(NORDiC|VOSTFR|SUBFRENCH)\b""")

// Several audio tracks, English usually among them; track selection picks it, though the default track may be another.
private val MULTI_LANGUAGE = Regex("""(?i)\b(MULTi|DUAL)\b""")

/**
 * Every answering indexer's results, the first indexer's first. A release several indexers list is kept once, from
 * the first that lists it. Throws the first indexer's failure only when none answered.
 */
internal fun mergeResults(perIndexer: List<Result<List<NewznabItem>>>): List<NewznabItem> {
    if (perIndexer.isNotEmpty() && perIndexer.all { it.isFailure }) {
        perIndexer.first().exceptionOrNull()?.let { throw it }
    }
    // ponytail: duplicates go by title, so a live repost named like a dead post is dropped; compare NZB contents
    // if that turns out to matter.
    return perIndexer
        .flatMap { it.getOrDefault(emptyList()) }
        .distinctBy { it.title.lowercase() }
}

/**
 * The part of a release name where tags go, after the title, so a title's own words are not read as tags: "Italian
 * Recipe (2020)" is not tagged Italian. A name with no year or season is all tags.
 */
internal fun tagSection(title: String): String = TITLE_END.find(title)
    ?.let { title.substring(it.range.last + 1) }
    ?: title

/**
 * Drops releases dubbed into a language other than [language] or [fallbackLanguage] (null: one release names never
 * mark, so any dub) and releases from groups in [ranking].blockedGroups, then orders the rest best first: not
 * previously failed, not a [fallbackLanguage] dub, matching [preferredReleaseGroup] when set, in [language] only,
 * untagged too when [untaggedFits], then multi-language, then other untagged; supported video codecs then bitrate
 * ceiling from [client] (soft-demoted, preferring the lightest stream when every release exceeds the cap, when
 * [runtimeMinutes] is known); resolution by [ranking].maxQuality; size and age caps (soft-demoted); HDR, REMUX, and
 * codec preferences; global [ranking].preferredGroups; then newest, since older posts are likelier to have expired or
 * missing articles.
 */
internal fun rankSources(
    items: List<NewznabItem>,
    failedIds: Set<String>,
    now: ZonedDateTime,
    language: Language?,
    untaggedFits: Boolean,
    preferredReleaseGroup: String? = null,
    ranking: RankingPreferences = RankingPreferences.DEFAULT,
    client: ClientCapabilities = ClientCapabilities.NONE,
    runtimeMinutes: Int? = null,
    fallbackLanguage: Language? = language,
): List<Source> {
    val preferred = preferredReleaseGroup?.trim()?.lowercase()?.ifEmpty { null }
    return items
        .filterNot { YEAR_RANGE.containsMatchIn(it.title) }
        .distinctBy { it.guid }
        .map { item ->
            val rawTags = tagSection(item.title)
            // Subtitle languages say nothing of the audio, so language detection must not see them.
            val languageTags = rawTags.replace(SUBTITLE_LANGUAGES, " ")
            val source = Source(
                id = item.guid,
                releaseName = item.title,
                sizeBytes = item.sizeBytes,
                ageDays = item.published?.let { Duration.between(it, now).toDays().toInt() },
                resolution = RESOLUTION.find(item.title)?.groupValues?.get(1)?.toInt(),
                releaseGroup = parseReleaseGroupName(item.title),
                previouslyFailed = item.guid in failedIds,
            )
            RankedCandidate(
                source = source,
                tags = languageTags,
                attributes = parseReleaseAttributes(rawTags),
                estimatedBitrateBps = estimatedBitrateBps(
                    sizeBytes = source.sizeBytes,
                    runtimeMinutes = runtimeMinutes,
                ),
            )
        }
        .filterNot { NOT_ONE_VIDEO.containsMatchIn(it.tags) }
        .filterNot {
            isDubbed(
                tags = it.tags,
                language = language,
            ) && isDubbed(
                tags = it.tags,
                language = fallbackLanguage,
            )
        }
        .filterNot { ranking.isBlocked(it.source.releaseGroup) }
        .sortedWith(
            compareBy<RankedCandidate> { it.source.previouslyFailed }
                .thenBy {
                    isDubbed(
                        tags = it.tags,
                        language = language,
                    )
                }
                .thenBy { preferred != null && it.source.releaseGroup?.lowercase() != preferred }
                .thenBy {
                    languageRank(
                        tags = it.tags,
                        language = language,
                        untaggedFits = untaggedFits,
                    )
                }
                .thenBy { client.isUnsupportedCodec(it.attributes.codec) }
                .thenBy { client.exceedsMaxBitrate(it.estimatedBitrateBps) }
                .thenBy {
                    // When every release exceeds the cap, prefer the lightest stream instead of the heaviest.
                    if (client.exceedsMaxBitrate(it.estimatedBitrateBps)) {
                        it.estimatedBitrateBps ?: Long.MAX_VALUE
                    } else {
                        0L
                    }
                }
                .thenBy { ranking.maxQuality.rank(it.source.resolution) }
                .thenBy { ranking.exceedsMaxSize(it.source.sizeBytes) }
                .thenBy { ranking.exceedsMaxAge(it.source.ageDays) }
                .thenBy {
                    ranking.hdr.rank(
                        isDolbyVision = it.attributes.isDolbyVision,
                        isHdr = it.attributes.isHdr,
                    )
                }
                .thenBy { ranking.remux.rank(it.attributes.isRemux) }
                .thenBy { ranking.codec.rank(it.attributes.codec) }
                .thenBy { ranking.preferredGroupRank(it.source.releaseGroup) }
                .thenBy { it.source.ageDays ?: Int.MAX_VALUE },
        )
        .map { it.source }
}

/** Average release bitrate in bits/sec from [sizeBytes] and [runtimeMinutes], or null when either is unknown. */
internal fun estimatedBitrateBps(
    sizeBytes: Long,
    runtimeMinutes: Int?,
): Long? {
    val minutes = runtimeMinutes?.takeIf { it > 0 } ?: return null
    if (sizeBytes <= 0L) return null
    return (sizeBytes * BITS_PER_BYTE) / (minutes * SECONDS_PER_MINUTE)
}

private class RankedCandidate(
    val source: Source,
    val tags: String,
    val attributes: ReleaseAttributes,
    val estimatedBitrateBps: Long?,
)

/**
 * Whether a release's [tags] (see [tagSection], subtitle languages removed) name only languages other than
 * [language].
 */
private fun isDubbed(
    tags: String,
    language: Language?,
): Boolean {
    val foreign = UNLISTED_FOREIGN.containsMatchIn(tags) ||
        Language.entries.any { it != language && it.releaseTag.containsMatchIn(tags) }

    return foreign && language?.releaseTag?.containsMatchIn(tags) != true && !MULTI_LANGUAGE.containsMatchIn(tags)
}

/** 0 for a release in [language] only (or untagged, when [untaggedFits]), 1 for multi-language, 2 for untagged. */
private fun languageRank(
    tags: String,
    language: Language?,
    untaggedFits: Boolean,
) = when {
    MULTI_LANGUAGE.containsMatchIn(tags) -> 1
    language?.releaseTag?.containsMatchIn(tags) == true -> 0
    untaggedFits -> 0
    else -> 2
}
