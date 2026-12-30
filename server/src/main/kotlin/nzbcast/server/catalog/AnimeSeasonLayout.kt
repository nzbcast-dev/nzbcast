package nzbcast.server.catalog

import nzbcast.server.EpisodeNumber
import nzbcast.server.catalog.tmdb.SPECIALS_GROUP_NAME
import nzbcast.server.catalog.tmdb.TmdbDetail
import nzbcast.server.catalog.tmdb.TmdbEpisodeGroup
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.SeasonSummary

/**
 * Bidirectional one-to-one mapping between TMDB's regular `(season, episode)` numbering and a TMDB episode group's
 * seasonal layout for an anime show. Specials (season 0) stay in TMDB's numbering.
 */
class AnimeSeasonLayout private constructor(
    val seasons: List<SeasonSummary>,
    private val episodesBySeason: Map<Int, List<EpisodeSummary>>,
    private val presentedToTmdb: Map<EpisodeNumber, EpisodeNumber>,
    private val tmdbToPresented: Map<EpisodeNumber, EpisodeNumber>,
) {
    fun episodes(season: Int): List<EpisodeSummary>? = episodesBySeason[season]

    fun toTmdb(episode: EpisodeNumber): EpisodeNumber = presentedToTmdb[episode] ?: episode

    fun toPresented(episode: EpisodeNumber): EpisodeNumber = tmdbToPresented[episode] ?: episode

    companion object {
        /**
         * Builds a seasonal layout from [group] when it maps every regular episode of [detail] one-to-one across more
         * than one regular season and changes at least one episode's `(season, episode)`. Returns null for incomplete
         * groups, duplicate entries, or regular groups containing specials.
         */
        fun from(
            detail: TmdbDetail,
            group: TmdbEpisodeGroup,
        ): AnimeSeasonLayout? {
            val regularGroups = regularGroups(group)
            if (regularGroups.size <= 1) return null
            if (regularGroups.map { it.order }.distinct().size != regularGroups.size) return null

            val expected = regularEpisodes(detail)
            if (expected.isEmpty()) return null

            val built = regularGroups.map(::buildSeason)
            val numberPairs = built.flatMap { it.numberPairs }
            val tmdbNumbers = numberPairs.map { [_, tmdb] -> tmdb }
            if (tmdbNumbers.size != expected.size || tmdbNumbers.toSet() != expected) return null
            if (numberPairs.none { [presented, tmdb] -> presented != tmdb }) return null

            val seasons = built.map { it.summary } + specialsSeason(detail)
            val episodesBySeason = built.associate { it.summary.number to it.episodes }
            val presentedToTmdb = numberPairs.associate { [presented, tmdb] -> presented to tmdb }
            val tmdbToPresented = numberPairs.associate { [presented, tmdb] -> tmdb to presented }

            return AnimeSeasonLayout(
                seasons = seasons,
                episodesBySeason = episodesBySeason,
                presentedToTmdb = presentedToTmdb,
                tmdbToPresented = tmdbToPresented,
            )
        }
    }
}

private class BuiltSeason(
    val summary: SeasonSummary,
    val episodes: List<EpisodeSummary>,
    val numberPairs: List<Pair<EpisodeNumber, EpisodeNumber>>,
)

private fun regularGroups(group: TmdbEpisodeGroup): List<TmdbEpisodeGroup.Season> = group.groups
    .filter { season ->
        season.order >= 1 &&
            !season.name.equals(
                other = SPECIALS_GROUP_NAME,
                ignoreCase = true,
            ) &&
            season.episodes.isNotEmpty()
    }
    .sortedBy { it.order }

private fun regularEpisodes(detail: TmdbDetail): Set<EpisodeNumber> = detail.seasons
    .filter { it.seasonNumber >= 1 && it.episodeCount > 0 }
    .flatMapTo(mutableSetOf()) { season ->
        (1..season.episodeCount).map { number ->
            EpisodeNumber(
                season = season.seasonNumber,
                episode = number,
            )
        }
    }

private fun buildSeason(group: TmdbEpisodeGroup.Season): BuiltSeason {
    val seasonNumber = group.order
    val sorted = group.episodes.sortedWith(
        compareBy(
            { it.order },
            { it.seasonNumber },
            { it.episodeNumber },
        ),
    )

    val episodes = mutableListOf<EpisodeSummary>()
    val numberPairs = mutableListOf<Pair<EpisodeNumber, EpisodeNumber>>()

    for ([index, episode] in sorted.withIndex()) {
        val presentedNumber = index + 1
        val presented = EpisodeNumber(
            season = seasonNumber,
            episode = presentedNumber,
        )
        val tmdb = EpisodeNumber(
            season = episode.seasonNumber,
            episode = episode.episodeNumber,
        )

        numberPairs += presented to tmdb
        episodes += EpisodeSummary(
            season = seasonNumber,
            number = presentedNumber,
            name = episode.name,
            overview = episode.overview,
            stillUrl = episode.stillPath?.let { "$STILL_BASE_URL$it" },
            airDate = episode.airDate,
            runtimeMinutes = episode.runtime,
        )
    }

    return BuiltSeason(
        summary = SeasonSummary(
            number = seasonNumber,
            name = group.name.ifBlank { "Season $seasonNumber" },
            episodeCount = episodes.size,
        ),
        episodes = episodes,
        numberPairs = numberPairs,
    )
}

private fun specialsSeason(detail: TmdbDetail): List<SeasonSummary> = listOfNotNull(
    detail.seasons.firstOrNull { it.seasonNumber == 0 }?.let { specials ->
        SeasonSummary(
            number = specials.seasonNumber,
            name = specials.name,
            episodeCount = specials.episodeCount,
        )
    },
)
