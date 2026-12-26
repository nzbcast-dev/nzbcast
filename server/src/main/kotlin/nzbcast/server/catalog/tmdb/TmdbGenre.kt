package nzbcast.server.catalog.tmdb

import kotlinx.serialization.Serializable

@Serializable
data class TmdbGenre(
    val id: Int = 0,
    val name: String,
)
