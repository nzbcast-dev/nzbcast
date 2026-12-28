package nzbcast.jellyfin.items

import kotlinx.serialization.Serializable

/** A top-level catalog title in Jellyfin responses: either a [MovieItem] or a [SeriesItem]. */
@Serializable
internal sealed interface TitleItem : JellyfinItem {
    val productionYear: Int?
    val premiereDate: String?
    val overview: String?
    val genres: List<String>?
    val communityRating: Double?
    val criticRating: Int?
    val officialRating: String?
    val studio: String?
    val runTimeTicks: Long?
}
