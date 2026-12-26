package nzbcast.jellyfin.browse.genres

import kotlinx.serialization.Serializable

/** What a list can be filtered by, returned by `/Items/Filters2`. */
@Serializable
internal data class ItemFilters(
    val genres: List<NamedId> = emptyList(),
    val tags: List<String> = emptyList(),
)
