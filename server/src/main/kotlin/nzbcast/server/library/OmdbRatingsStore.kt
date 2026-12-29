package nzbcast.server.library

import nzbcast.shared.catalog.Ratings
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.time.Duration.Companion.days

private val RATED_TTL = 30.days
private val UNRATED_TTL = 7.days

/**
 * Persists OMDb scores in SQLite so server restarts do not re-burn the daily OMDb quota.
 * Rated titles stay valid for [RATED_TTL], while valid responses with no scores yet recheck after [UNRATED_TTL].
 */
class OmdbRatingsStore(
    private val database: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Returns cached ratings for [imdbId] if present and not expired, or null otherwise. */
    suspend fun find(imdbId: String): Ratings? = database.query {
        val row = OmdbRatingsTable
            .selectAll()
            .where { OmdbRatingsTable.imdbId eq imdbId }
            .singleOrNull()
            ?: return@query null

        val ratings = Ratings(
            rottenTomatoesPercent = row[OmdbRatingsTable.rottenTomatoesPercent],
            imdbRating = row[OmdbRatingsTable.imdbRating],
        )
        val ttl = if (ratings.hasScores()) RATED_TTL else UNRATED_TTL
        val ageMillis = clock() - row[OmdbRatingsTable.fetchedAt]
        if (ageMillis < 0 || ageMillis >= ttl.inWholeMilliseconds) return@query null

        ratings
    }

    /** Upserts [ratings] for [imdbId] stamped with the current clock time. */
    suspend fun save(
        imdbId: String,
        ratings: Ratings,
    ) = database.query {
        OmdbRatingsTable.upsert {
            it[OmdbRatingsTable.imdbId] = imdbId
            it[rottenTomatoesPercent] = ratings.rottenTomatoesPercent
            it[imdbRating] = ratings.imdbRating
            it[fetchedAt] = clock()
        }
        Unit
    }

    private fun Ratings.hasScores(): Boolean =
        rottenTomatoesPercent != null || imdbRating != null
}
