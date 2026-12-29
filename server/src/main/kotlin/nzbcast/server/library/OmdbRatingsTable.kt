package nzbcast.server.library

import org.jetbrains.exposed.v1.core.Table

/** Cached OMDb ratings by IMDb id, with when they were fetched. */
object OmdbRatingsTable : Table("omdb_ratings") {
    val imdbId = varchar("imdb_id", 32)
    val rottenTomatoesPercent = integer("rotten_tomatoes_percent").nullable()
    val imdbRating = double("imdb_rating").nullable()
    val fetchedAt = long("fetched_at")

    override val primaryKey = PrimaryKey(imdbId)
}
