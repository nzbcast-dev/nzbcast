package nzbcast.server.catalog.tmdb

import kotlinx.serialization.Serializable

@Serializable
data class TmdbGenreList(
    val genres: List<TmdbGenre> = emptyList(),
)
