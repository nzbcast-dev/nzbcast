package nzbcast.server.library

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import nzbcast.server.EpisodeNumber
import nzbcast.server.PlaybackTuning
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.library.ResumePoint
import nzbcast.shared.catalog.SeasonSummary
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.library.WatchedChange

/** Watch progress: resume points, watched marks and Continue watching. */
class ProgressStore(
    private val database: Database,
    private val watchedFraction: Double = PlaybackTuning().watchedFraction,
) {
    data class TitleSnapshot(
        val watchedEpisodeCounts: Map<Int, Int>,
        val resume: ResumePoint?,
        val lastPlayedAt: Long?,
        val isMovieWatched: Boolean,
    )

    /** Reads all progress for one title in a single query. */
    suspend fun titleProgressSnapshot(
        type: MediaType,
        tmdbId: Int,
        seasons: List<SeasonSummary>,
        mapEpisode: (EpisodeNumber) -> EpisodeNumber = { it },
    ): TitleSnapshot {
        val entries = database.query {
            titleProgress(
                type = type,
                tmdbId = tmdbId,
            ).map { row -> row.toEntry(mapEpisode = mapEpisode) }
        }
        return TitleSnapshot(
            watchedEpisodeCounts = if (type == MediaType.SHOW) {
                entries.filter { it.watched }
                    .groupingBy { it.season }
                    .eachCount()
            } else {
                emptyMap()
            },
            resume = computeResumePoint(
                entries = entries,
                type = type,
                seasons = seasons,
            ),
            lastPlayedAt = entries.maxOfOrNull { it.updatedAt },
            isMovieWatched = type == MediaType.MOVIE && entries.any { it.watched },
        )
    }
    /** Playing a watched item again keeps it watched. Returns true when this report reached the watched threshold. */
    suspend fun record(report: ProgressReport): Boolean = database.query {
        val [season, episode] = report.target.seasonAndEpisode()
        val watchedBefore = ProgressTable.selectAll()
            .where {
                (ProgressTable.type eq report.title.type.name) and
                    (ProgressTable.tmdbId eq report.title.tmdbId) and
                    (ProgressTable.season eq season) and
                    (ProgressTable.episode eq episode)
            }
            .any { it[ProgressTable.watched] }
        val finished = report.durationSeconds > 0 &&
            report.positionSeconds >= report.durationSeconds * watchedFraction
        ProgressTable.upsert {
            it.progressRow(
                title = report.title,
                season = season,
                episode = episode,
                updatedAt = System.currentTimeMillis(),
                positionSeconds = report.positionSeconds,
                durationSeconds = report.durationSeconds,
                watched = watchedBefore || finished,
                sourceId = report.sourceId,
            )
        }
        finished
    }

    /** Marking watched records a finished play now, so Continue moves past it; unmarking forgets the item. */
    suspend fun setWatched(change: WatchedChange) = database.query {
        val [season, episode] = change.target.seasonAndEpisode()
        if (!change.watched) {
            ProgressTable.deleteWhere {
                (ProgressTable.type eq change.title.type.name) and
                    (ProgressTable.tmdbId eq change.title.tmdbId) and
                    (ProgressTable.season eq season) and
                    (ProgressTable.episode eq episode)
            }
            return@query
        }
        ProgressTable.upsert {
            it.progressRow(
                title = change.title,
                season = season,
                episode = episode,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    /**
     * Marks every episode of [seasons] watched, or clears them. Marked episodes get increasing timestamps in story
     * order, so the last one reads as the latest and Continue moves past it. Marking also hides the show from
     * Continue watching until it is played again.
     */
    suspend fun setSeasonsWatched(
        title: TitleSummary,
        seasons: List<SeasonSummary>,
        watched: Boolean,
    ) = database.query {
        val numbers = seasons.map { it.number }
        if (!watched) {
            ProgressTable.deleteWhere {
                (ProgressTable.type eq title.type.name) and
                    (ProgressTable.tmdbId eq title.tmdbId) and
                    (ProgressTable.season inList numbers)
            }
            return@query
        }
        val episodes = seasons
            .sortedBy { it.number }
            .flatMap { season ->
                (1..season.episodeCount).map { number ->
                    EpisodeNumber(
                        season = season.number,
                        episode = number,
                    )
                }
            }
        markWatched(
            title = title,
            episodes = episodes,
        )
    }

    /**
     * Marks an explicit list of TMDB [EpisodeNumber]s watched, or clears them. Used when a presented season maps to
     * non-contiguous or cross-season TMDB episodes.
     */
    suspend fun setEpisodesWatched(
        title: TitleSummary,
        episodes: List<EpisodeNumber>,
        watched: Boolean,
    ) = database.query {
        if (episodes.isEmpty()) return@query

        if (!watched) {
            episodes.groupBy(
                keySelector = { it.season },
                valueTransform = { it.episode },
            ).forEach { [seasonNumber, episodeNumbers] ->
                ProgressTable.deleteWhere {
                    (ProgressTable.type eq title.type.name) and
                        (ProgressTable.tmdbId eq title.tmdbId) and
                        (ProgressTable.season eq seasonNumber) and
                        (ProgressTable.episode inList episodeNumbers)
                }
            }
            return@query
        }

        markWatched(
            title = title,
            episodes = episodes,
        )
    }

    private fun markWatched(
        title: TitleSummary,
        episodes: List<EpisodeNumber>,
    ) {
        val now = System.currentTimeMillis()
        ProgressTable.batchUpsert(episodes.withIndex()) { [index, episode] ->
            progressRow(
                title = title,
                season = episode.season,
                episode = episode.episode,
                updatedAt = now - episodes.size + index,
            )
        }
        hide(
            type = title.type,
            tmdbId = title.tmdbId,
            at = now,
        )
    }

    suspend fun hideFromContinueWatching(
        type: MediaType,
        tmdbId: Int,
    ) = database.query { hide(type, tmdbId, System.currentTimeMillis()) }

    /** Watched episodes per season number. */
    suspend fun watchedEpisodeCounts(showId: Int): Map<Int, Int> = database.query {
        titleProgress(MediaType.SHOW, showId)
            .filter { it[ProgressTable.watched] }
            .groupingBy { it[ProgressTable.season] }
            .eachCount()
    }

    /** TMDB ids of watched movies, or shows with at least one watched episode. */
    suspend fun watchedTitleIds(type: MediaType): Set<Int> = database.query {
        ProgressTable
            .select(ProgressTable.tmdbId)
            .where { (ProgressTable.type eq type.name) and (ProgressTable.watched eq true) }
            .withDistinct()
            .mapTo(mutableSetOf()) { it[ProgressTable.tmdbId] }
    }

    private fun hide(
        type: MediaType,
        tmdbId: Int,
        at: Long,
    ) {
        ContinueHiddenTable.upsert {
            it[ContinueHiddenTable.type] = type.name
            it[ContinueHiddenTable.tmdbId] = tmdbId
            it[hiddenAt] = at
        }
    }

    /**
     * Titles to pick up again, most recent first: anything stopped part way, plus shows whose last episode was
     * finished (their next episode waits). Titles removed from the row stay out until played again. A show with no
     * next episode is still listed here; a frontend drops it when the show's detail has no resume point.
     */
    suspend fun continueWatching(): List<TitleSummary> = database.query {
        val hiddenAt = ContinueHiddenTable.selectAll().associate { row ->
            (row[ContinueHiddenTable.type] to row[ContinueHiddenTable.tmdbId]) to row[ContinueHiddenTable.hiddenAt]
        }
        ProgressTable.selectAll()
            .orderBy(ProgressTable.updatedAt, SortOrder.DESC)
            .distinctBy { it[ProgressTable.type] to it[ProgressTable.tmdbId] }
            .filter { !it[ProgressTable.watched] || it[ProgressTable.type] == MediaType.SHOW.name }
            .filter { row ->
                val hidden = hiddenAt[row[ProgressTable.type] to row[ProgressTable.tmdbId]] ?: return@filter true
                row[ProgressTable.updatedAt] > hidden
            }
            .map { row ->
                TitleSummary(
                    tmdbId = row[ProgressTable.tmdbId],
                    type = MediaType.valueOf(row[ProgressTable.type]),
                    name = row[ProgressTable.name],
                    year = row[ProgressTable.year],
                    posterUrl = row[ProgressTable.posterUrl],
                )
            }
    }

    /**
     * Null when the title was never played, a movie was finished, or a show has no episode after the furthest one
     * watched. A show goes by how far the viewer has got, not by what played last: an episode in progress resumes
     * only when it comes after every watched one, so replaying an earlier episode does not pull the show back.
     */
    suspend fun resumePoint(
        type: MediaType,
        tmdbId: Int,
        seasons: List<SeasonSummary>,
    ): ResumePoint? {
        val entries = database.query {
            titleProgress(
                type = type,
                tmdbId = tmdbId,
            ).map { it.toEntry() }
        }
        return computeResumePoint(
            entries = entries,
            type = type,
            seasons = seasons,
        )
    }

    private fun computeResumePoint(
        entries: List<ProgressEntry>,
        type: MediaType,
        seasons: List<SeasonSummary>,
    ): ResumePoint? {
        val latest = entries.maxByOrNull { it.updatedAt } ?: return null
        // Specials are not a place in the story.
        val furthestWatched = entries
            .filter { it.watched && it.season > 0 }
            .maxWithOrNull(compareBy({ it.season }, { it.episode }))
        val latestIsAhead = furthestWatched == null || latest.isAfter(furthestWatched)
        if (!latest.watched && (type == MediaType.MOVIE || latestIsAhead)) {
            return ResumePoint(
                target = latest.target(),
                positionSeconds = latest.positionSeconds,
                durationSeconds = latest.durationSeconds,
                sourceId = latest.sourceId,
            )
        }
        val episode = furthestWatched?.target() as? PlayTarget.Episode ?: return null
        return nextEpisode(
            current = episode,
            seasons = seasons,
        )?.let {
            ResumePoint(
                target = it,
                positionSeconds = 0.0,
            )
        }
    }

    /** When any of the title was last played or marked watched, in epoch milliseconds; null when none of it was. */
    suspend fun lastPlayedAt(
        type: MediaType,
        tmdbId: Int,
    ): Long? = database.query {
        titleProgress(
            type = type,
            tmdbId = tmdbId,
        ).maxOfOrNull { it[ProgressTable.updatedAt] }
    }

    /** Progress per episode number in one season. */
    suspend fun episodeProgress(
        showId: Int,
        season: Int,
    ): Map<Int, EpisodeProgress> = database.query {
        titleProgress(MediaType.SHOW, showId)
            .filter { it[ProgressTable.season] == season }
            .associate { row -> row[ProgressTable.episode] to row.toEpisodeProgress() }
    }

    /** Progress for every episode of a show, keyed by TMDB [EpisodeNumber]. */
    suspend fun allEpisodeProgress(showId: Int): Map<EpisodeNumber, EpisodeProgress> = database.query {
        titleProgress(
            type = MediaType.SHOW,
            tmdbId = showId,
        ).associate { row ->
            EpisodeNumber(
                season = row[ProgressTable.season],
                episode = row[ProgressTable.episode],
            ) to row.toEpisodeProgress()
        }
    }

    private fun titleProgress(
        type: MediaType,
        tmdbId: Int,
    ): List<ResultRow> = ProgressTable.selectAll()
        .where { (ProgressTable.type eq type.name) and (ProgressTable.tmdbId eq tmdbId) }
        .toList()

}

/** Fills a progress row; the defaults describe an item marked watched by hand rather than played. */
private fun UpdateBuilder<*>.progressRow(
    title: TitleSummary,
    season: Int,
    episode: Int,
    updatedAt: Long,
    positionSeconds: Double = 0.0,
    durationSeconds: Double = 0.0,
    watched: Boolean = true,
    sourceId: String? = null,
) {
    this[ProgressTable.type] = title.type.name
    this[ProgressTable.tmdbId] = title.tmdbId
    this[ProgressTable.season] = season
    this[ProgressTable.episode] = episode
    this[ProgressTable.positionSeconds] = positionSeconds
    this[ProgressTable.durationSeconds] = durationSeconds
    this[ProgressTable.watched] = watched
    this[ProgressTable.updatedAt] = updatedAt
    this[ProgressTable.sourceId] = sourceId
    this[ProgressTable.name] = title.name
    this[ProgressTable.year] = title.year
    this[ProgressTable.posterUrl] = title.posterUrl
}

private fun PlayTarget.seasonAndEpisode(): Pair<Int, Int> = when (this) {
    is PlayTarget.Movie -> 0 to 0
    is PlayTarget.Episode -> season to episode
}

private data class ProgressEntry(
    val type: MediaType,
    val tmdbId: Int,
    val season: Int,
    val episode: Int,
    val positionSeconds: Double,
    val durationSeconds: Double,
    val watched: Boolean,
    val updatedAt: Long,
    val sourceId: String?,
)

private fun ResultRow.toEntry(
    mapEpisode: (EpisodeNumber) -> EpisodeNumber = { it },
): ProgressEntry {
    val mapped = mapEpisode(
        EpisodeNumber(
            season = this[ProgressTable.season],
            episode = this[ProgressTable.episode],
        ),
    )
    return ProgressEntry(
        type = MediaType.valueOf(this[ProgressTable.type]),
        tmdbId = this[ProgressTable.tmdbId],
        season = mapped.season,
        episode = mapped.episode,
        positionSeconds = this[ProgressTable.positionSeconds],
        durationSeconds = this[ProgressTable.durationSeconds],
        watched = this[ProgressTable.watched],
        updatedAt = this[ProgressTable.updatedAt],
        sourceId = this[ProgressTable.sourceId],
    )
}

private fun ResultRow.toEpisodeProgress(): EpisodeProgress {
    val duration = this[ProgressTable.durationSeconds]
    val position = this[ProgressTable.positionSeconds]
    return EpisodeProgress(
        watchedFraction = when {
            this[ProgressTable.watched] -> 1.0
            duration > 0 -> position / duration
            else -> 0.0
        },
        positionSeconds = position,
        lastPlayedAt = this[ProgressTable.updatedAt],
    )
}

private fun ProgressEntry.isAfter(other: ProgressEntry): Boolean =
    compareValuesBy(this, other, { it.season }, { it.episode }) > 0

private fun ProgressEntry.target(): PlayTarget = if (type == MediaType.MOVIE) {
    PlayTarget.Movie(tmdbId)
} else {
    PlayTarget.Episode(
        tmdbId = tmdbId,
        season = season,
        episode = episode,
    )
}

/** The episode after [current]: the next in its season, else the first of the next regular season. */
internal fun nextEpisode(
    current: PlayTarget.Episode,
    seasons: List<SeasonSummary>,
): PlayTarget.Episode? {
    val episodeCount = seasons.firstOrNull { it.number == current.season }?.episodeCount ?: 0
    if (current.episode < episodeCount) return current.copy(episode = current.episode + 1)
    val nextSeason = seasons.filter { it.number > current.season && it.episodeCount > 0 }.minByOrNull { it.number }
    return nextSeason?.let { current.copy(season = it.number, episode = 1) }
}
