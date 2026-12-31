package nzbcast.server.library

import org.jetbrains.exposed.v1.core.Table

/** Remembered audio and subtitle track preferences per TV series (keyed by TMDB show id). */
object SeriesTrackSelectionTable : Table("series_track_selection") {
    val tmdbId = integer("tmdb_id")
    val audioLanguage = varchar("audio_language", 32).nullable()
    val subtitleMode = varchar("subtitle_mode", 16).nullable()
    val subtitleLanguage = varchar("subtitle_language", 32).nullable()
    val subtitleKind = varchar("subtitle_kind", 32).nullable()
    val subtitleAudioLanguage = varchar("subtitle_audio_language", 32).nullable()
    val seriesName = varchar("series_name", 512).nullable()
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(tmdbId)
}
