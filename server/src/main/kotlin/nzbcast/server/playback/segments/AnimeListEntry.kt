package nzbcast.server.playback.segments

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

private const val KEY_TV = "tv"
private const val KEY_TMDB = "tmdb"
private const val KEY_TVDB = "tvdb"

/**
 * One entry from Fribb's `anime-list-mini.json`, capturing only the fields needed to map TMDB episodes to MyAnimeList.
 */
@Serializable
internal data class AnimeListEntry(
    @SerialName("mal_id")
    val myAnimeListId: Int? = null,
    val type: String? = null,
    @SerialName("themoviedb_id")
    val tmdbId: JsonElement? = null,
    val season: JsonElement? = null,
    @SerialName("episode_offset")
    val episodeOffset: JsonElement? = null,
) {
    val tmdbTvId: Int?
        get() = when (val id = tmdbId) {
            is JsonObject -> id.intField(KEY_TV)
            is JsonPrimitive -> id.intOrNull
            else -> null
        }

    val tmdbSeason: Int?
        get() = season.intField(KEY_TMDB)

    val tvdbSeason: Int?
        get() = season.intField(KEY_TVDB)

    val tmdbEpisodeOffset: Int?
        get() = episodeOffset.intField(KEY_TMDB)

    val tvdbEpisodeOffset: Int?
        get() = episodeOffset.intField(KEY_TVDB)
}

private fun JsonElement?.intField(key: String): Int? =
    (this as? JsonObject)?.get(key)?.let { it as? JsonPrimitive }?.intOrNull
