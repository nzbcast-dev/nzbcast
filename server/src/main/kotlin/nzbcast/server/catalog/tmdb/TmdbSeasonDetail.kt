package nzbcast.server.catalog.tmdb

import kotlinx.serialization.Serializable

@Serializable
data class TmdbSeasonDetail(val episodes: List<TmdbEpisode> = emptyList())
