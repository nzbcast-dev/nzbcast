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
    ): TitleSnapshot {
        val rows = database.query {
            titleProgress(
                type = type,
                tmdbId = tmdbId,
            )
        }
        return TitleSnapshot(
            watchedEpisodeCounts = if (type == MediaType.SHOW) {
                rows.filter { it[ProgressTable.watched] }
                    .groupingBy { it[ProgressTable.season] }
                    .eachCount()
            } else {
                emptyMap()
            },
            resume = computeResumePoint(
                rows = rows,
                type = type,
                seasons = seasons,
            ),
            lastPlayedAt = rows.maxOfOrNull { it[ProgressTable.updatedAt] },
            isMovieWatched = type == MediaType.MOVIE && rows.any { it[ProgressTable.watched] },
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
        val now = System.currentTimeMillis()
        val episodes = seasons
            .sortedBy { it.number }
            .flatMap { season -> (1..season.episodeCount).map { season.number to it } }
        ProgressTable.batchUpsert(episodes.withIndex()) { [index, episode] ->
            progressRow(
                title = title,
                season = episode.first,
                episode = episode.second,
                updatedAt = now - episodes.size + index,
            )
        }
        hide(title.type, title.tmdbId, now)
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
        val rows = database.query {
            titleProgress(
                type = type,
                tmdbId = tmdbId,
            )
        }
        return computeResumePoint(
            rows = rows,
            type = type,
            seasons = seasons,
        )
    }

    private fun computeResumePoint(
        rows: List<ResultRow>,
        type: MediaType,
        seasons: List<SeasonSummary>,
    ): ResumePoint? {
        val latest = rows.maxByOrNull { it[ProgressTable.updatedAt] } ?: return null
        // Specials are not a place in the story.
        val furthestWatched = rows
            .filter { it[ProgressTable.watched] && it[ProgressTable.season] > 0 }
            .maxWithOrNull(compareBy({ it[ProgressTable.season] }, { it[ProgressTable.episode] }))
        val latestIsAhead = furthestWatched == null || latest.isAfter(furthestWatched)
        if (!latest[ProgressTable.watched] && (type == MediaType.MOVIE || latestIsAhead)) {
            return ResumePoint(
                target = latest.target(),
                positionSeconds = latest[ProgressTable.positionSeconds],
                durationSeconds = latest[ProgressTable.durationSeconds],
                sourceId = latest[ProgressTable.sourceId],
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
            .associate { row ->
                val duration = row[ProgressTable.durationSeconds]
                val position = row[ProgressTable.positionSeconds]
                row[ProgressTable.episode] to EpisodeProgress(
                    watchedFraction = when {
                        row[ProgressTable.watched] -> 1.0
                        duration > 0 -> position / duration
                        else -> 0.0
                    },
                    positionSeconds = position,
                    lastPlayedAt = row[ProgressTable.updatedAt],
                )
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

private fun ResultRow.isAfter(other: ResultRow): Boolean =
    compareValuesBy(this, other, { it[ProgressTable.season] }, { it[ProgressTable.episode] }) > 0

private fun ResultRow.target(): PlayTarget = if (this[ProgressTable.type] == MediaType.MOVIE.name) {
    PlayTarget.Movie(this[ProgressTable.tmdbId])
} else {
    PlayTarget.Episode(
        tmdbId = this[ProgressTable.tmdbId],
        season = this[ProgressTable.season],
        episode = this[ProgressTable.episode],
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
