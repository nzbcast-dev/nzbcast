package nzbcast.server.catalog.tmdb

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val PRODUCTION_GROUP = 6
private const val TV_GROUP = 7
private const val SEASON_GROUP_NAME_TOKEN = "season"
internal const val SPECIALS_GROUP_NAME = "Specials"

/**
 * Another ordering of a show's episodes, such as anime TMDB keeps in one long season split into the seasons releases
 * use. [type] is TMDB's: 6 production, 7 TV, among others. [groups] come only with the group's own detail.
 */
@Serializable
data class TmdbEpisodeGroup(
    val id: String,
    val name: String,
    val type: Int,
    val groups: List<Season> = emptyList(),
) {
    @Serializable
    data class Season(
        val name: String = "",
        val order: Int,
        val episodes: List<Episode> = emptyList(),
    )

    @Serializable
    data class Episode(
        val order: Int,
        @SerialName("season_number") val seasonNumber: Int,
        @SerialName("episode_number") val episodeNumber: Int,
        val name: String = "",
        val overview: String = "",
        @SerialName("still_path") val stillPath: String? = null,
        @SerialName("air_date") val airDate: String? = null,
        val runtime: Int? = null,
    )
}

/** The ordering releases number seasons by: a TV group, else a production group called seasons. */
internal fun List<TmdbEpisodeGroup>.releaseOrdering(): TmdbEpisodeGroup? =
    firstOrNull { it.type == TV_GROUP }
        ?: firstOrNull {
            it.type == PRODUCTION_GROUP && it.name.contains(
                other = SEASON_GROUP_NAME_TOKEN,
                ignoreCase = true,
            )
        }
