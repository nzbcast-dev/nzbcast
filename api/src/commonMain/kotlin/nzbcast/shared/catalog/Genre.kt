package nzbcast.shared.catalog

import kotlinx.serialization.Serializable

/** A TMDB genre that titles can be filtered or browsed by. */
@Serializable
data class Genre(
    val id: Int,
    val name: String,
)
