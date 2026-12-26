package nzbcast.server.catalog.tmdb

import kotlinx.serialization.Serializable

/** A network, or a production company. */
@Serializable
data class TmdbCompany(val name: String)
